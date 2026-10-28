package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.OnlineUserService;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.SensitiveWordService;
import com.im.pivot.service.RedisMessageSubscriber;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.apache.commons.text.StringEscapeUtils;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;

/**
 * 世界聊天 WebSocket 信令处理器
 * 独立模块，负责世界频道的聊天、消息转发、断开连接等
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatWebSocketHandler extends TextWebSocketHandler implements WsChannelMonitor {

    private final OnlineUserService onlineUserService;
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    private final SensitiveWordService sensitiveWordService;
    private final IpRegionService ipRegionService;
    private final WorldFanoutEngine fanoutEngine;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");

    @PostConstruct
    public void registerCrossNodeHandler() {
        redisMessageSubscriber.registerHandler("world_chat", (msg, raw) -> {
            String payload = msg.getMessagePayload();
            if (payload == null || payload.isBlank()) return;
            // 只在订阅线程做入队，不在 Redis 线程里扫连接、写 socket
            fanoutEngine.broadcast(payload);
        });
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        SessionRegistry.get().register(channel(), session);
        String username = getUsernameFromSession(session);

        // 检测是否被顶号（新设备登录了同一个账号）。
        // 顶号提示已由主界面弹窗（/users/validateDevice 心跳校验）负责，这里不再下发任何提示消息，
        // 仅静默断开被顶号旧设备的世界频道连接；且必须按设备ID匹配，避免新登录设备首连被误踢。
        String deviceId = (String) session.getAttributes().get("deviceId");
        if (onlineUserService.isKickedDevice(username, deviceId)) {
            session.close(CloseStatus.NORMAL.withReason("账号在其他设备登录"));
            return;
        }

        fanoutEngine.register(session);
        // 刷新Redis心跳确保在线状态（核心在线逻辑，必须同步执行，不能丢弃）
        onlineUserService.refreshHeartbeat(username);

        // 不再补发历史消息：
        // 1) 每个新连接塞 50 条历史会让单连接发送队列（容量 64）几乎立即填满，
        //    实时消息一进来就触发“丢最旧”；
        // 2) 世界频道定位是“即时公共聊天”，历史回看已下线（前端列表从零开始）。
        // 这样握手路径上不再有 Redis 读和 50 次入队，2000 连接同时建连时也不会形成分配洪峰。
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String username = getUsernameFromSession(session);
        String payload = message.getPayload();

        if (payload != null && !payload.trim().isEmpty()) {
            // 先做敏感词过滤（打码），再做 XSS 转义，避免 HTML 实体影响匹配
            String filtered = sensitiveWordService.filter(payload.trim());
            String sanitized = sanitizeMessage(filtered);
            String clientIp = (String) session.getAttributes().get("ip");
            Map<String, Object> messageMap = new HashMap<>();
            messageMap.put("type", "message");
            messageMap.put("sender", username);
            messageMap.put("content", sanitized);
            messageMap.put("ipRegion", ipRegionService.getByIp(clientIp));
            messageMap.put("time", LocalDateTime.now().format(TIME_FORMATTER));
            broadcastMessage(objectMapper.writeValueAsString(messageMap));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        SessionRegistry.get().unregister(channel(), session);
        // 按 sessionId 移除，支持同一账号多端同时在线，互不覆盖
        fanoutEngine.unregister(session.getId());
        // 不从Redis移除在线状态，依赖TTL自动过期
        // 前端心跳继续维持TTL，用户仍在其他页面保持在线
    }

    // 获取用户名
    private String getUsernameFromSession(WebSocketSession session) {
        return (String) session.getAttributes().get("username");
    }

    // XSS过滤方法
    private String sanitizeMessage(String input) {
        String escaped = StringEscapeUtils.escapeHtml4(input);
        return escaped.replaceAll("(?i)<script.*?>|</script>|javascript:|onerror=|onload=", "");
    }

    /**
     * 广播一条世界频道消息。
     *
     * <p>广播线程只做非阻塞入队，真正的 socket 写由 fanout worker 完成；
     * 跨节点发布异步化，Redis 抖动/故障不影响本节点已完成的广播。
     * 世界频道不再缓存历史消息，因此没有额外的 Redis 写。</p>
     */
    private void broadcastMessage(String message) {
        fanoutEngine.broadcast(message);
        redisMessagePublisher.publishBroadcastAsync("world_chat", message);
    }

    @Override
    public String channel() {
        return "/wss/chat";
    }
}
