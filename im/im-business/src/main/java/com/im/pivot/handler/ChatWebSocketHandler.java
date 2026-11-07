package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.NicknameService;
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
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;

/**
 * 世界聊天 WebSocket 信令处理器
 * 独立模块，负责世界频道的聊天、消息转发、断开连接等
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatWebSocketHandler extends TextWebSocketHandler implements WsChannelMonitor {

    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    private final SensitiveWordService sensitiveWordService;
    private final IpRegionService ipRegionService;
    private final WorldFanoutEngine fanoutEngine;
    private final NicknameService nicknameService;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");

    @PostConstruct
    public void registerCrossNodeHandler() {
        redisMessageSubscriber.registerHandler("world_chat", (msg, raw) -> {
            String payload = msg.getMessagePayload();
            if (payload == null || payload.isBlank()) return;
            // 只在订阅线程做入队，不在 Redis 线程里扫连接、写 socket
            fanoutEngine.broadcast(WorldFanoutEngine.WORLD_CHANNEL, payload);
        });
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        SessionRegistry.get().register(channel(), session);
        fanoutEngine.register(session);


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
            // 展示名：昵称优先，缺失时回退账户号；sender 仍用于区分"是不是自己发的"
            messageMap.put("senderNickname", resolveNickname(session, username));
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

    /**
     * 取当前展示昵称。
     *
     * <p>走 {@link NicknameService} 的本地缓存（TTL 60s）：每帧消息只是一次内存查找，
     * 用户改名后最多 60 秒自动生效，不必重新握手；账户号不受影响，连接可继续使用。</p>
     */
    private String resolveNickname(WebSocketSession session, String username) {
        return nicknameService.of(username);
    }

    /**
     * 危险片段：{@code escapeHtml4} 之后标签外壳已经变成 {@code &lt;script&gt;}，
     * 只剩协议与事件属性还能匹配，因此不再保留 {@code <script.*?>} 分支（转义后永不命中）。
     * 预编译一次，避免每条消息都重新编译正则。
     */
    private static final Pattern DANGEROUS = Pattern.compile("(?i)javascript:|onerror=|onload=");

    // XSS过滤方法
    static String sanitizeMessage(String input) {
        String escaped = StringEscapeUtils.escapeHtml4(input);
        return DANGEROUS.matcher(escaped).replaceAll("");
    }

    /**
     * 广播一条世界频道消息。
     *
     * <p>广播线程只做非阻塞入队，真正的 socket 写由 fanout worker 完成；
     * 跨节点发布异步化，Redis 抖动/故障不影响本节点已完成的广播。
     * 世界频道不缓存历史消息，因此没有额外的 Redis 写。</p>
     */
    private void broadcastMessage(String message) {
        // 合批在出队侧完成：入队不合批、不等待，worker 出队时按频道合并
        fanoutEngine.broadcast(WorldFanoutEngine.WORLD_CHANNEL, message);
        redisMessagePublisher.publishBroadcastAsync("world_chat", message);
    }

    @Override
    public String channel() {
        return "/wss/chat";
    }
}
