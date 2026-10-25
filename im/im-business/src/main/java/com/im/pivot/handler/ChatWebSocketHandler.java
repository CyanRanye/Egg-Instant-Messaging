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
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 世界聊天 WebSocket 信令处理器
 * 独立模块，负责世界频道的聊天、消息转发、断开连接等
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatWebSocketHandler extends TextWebSocketHandler implements WsChannelMonitor {
    private static final String WORLD_CHAT_KEY = "world:chat:messages";
    private static final int WORLD_HISTORY_LIMIT = 50;

    /**
     * 写入历史消息并裁剪到最近 50 条、刷新 2 分钟 TTL，一次 Lua 调用完成，避免每条消息 3 次 Redis RTT。
     */
    private static final DefaultRedisScript<Long> CACHE_MESSAGE_SCRIPT = new DefaultRedisScript<>("""
            redis.call('RPUSH', KEYS[1], ARGV[1])
            redis.call('LTRIM', KEYS[1], -50, -1)
            redis.call('EXPIRE', KEYS[1], 120)
            return 1
            """, Long.class);

    private final RedisTemplate<String, Object> redisTemplate;
    private final OnlineUserService onlineUserService;
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    private final SensitiveWordService sensitiveWordService;
    private final IpRegionService ipRegionService;
    private final WorldFanoutEngine fanoutEngine;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");

    /**
     * 连接建立后的非实时通知线程池（历史消息补发）。
     * 用户聊天消息本身只做非阻塞入队，由 WorldFanoutEngine 的 worker 发送；
     * 历史消息补发仍需读 Redis，放在独立线程池，避免阻塞握手。
     * 有界队列 + 丢弃策略：高并发建连风暴时优先保证握手不被阻塞。
     */
    private static final ExecutorService JOIN_NOTIFY_EXECUTOR = new ThreadPoolExecutor(
            4, 16, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2000),
            r -> {
                Thread t = new Thread(r, "ws-join-notify");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.DiscardPolicy());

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

        // 历史消息补发异步化（移出握手线程），避免大量建连时阻塞 Tomcat 工作线程。
        // 注意：世界频道不再广播"XX 加入了世界频道"系统消息（原为 O(在线连接数) 的全量广播，
        // 大量建连时会形成消息洪峰撑爆堆内存），用户聊天消息实时性不受任何影响。
        JOIN_NOTIFY_EXECUTOR.execute(() -> {
            try {
                // 发送历史消息
                sendRecentMessages(session);
            } catch (Exception e) {
                log.warn("连接建立后的历史消息补发失败, username={}: {}", username, e.getMessage());
            }
        });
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
            broadcastMessage(objectMapper.writeValueAsString(messageMap)); // broadcastMessage内部已包含缓存逻辑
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

    // 广播普通消息
    private void broadcastMessage(String message) {
        broadcastMessage(message, true);
    }

    // 统一的广播方法
    private void broadcastMessage(String message, boolean isUserMessage) {
        // 广播线程只做非阻塞入队，真正的 socket 写由 fanout worker 完成
        fanoutEngine.broadcast(message);

        // 跨节点发布异步化，Redis 抖动/故障不影响本节点已完成的广播
        redisMessagePublisher.publishBroadcastAsync("world_chat", message);

        if (isUserMessage) {
            cacheMessage(message);
        }
    }

    // 发送最近的历史消息（走同一个有界发送队列，避免握手线程/直接写 socket）
    private void sendRecentMessages(WebSocketSession session) {
        List<Object> recentMessages = redisTemplate.opsForList()
                .range(WORLD_CHAT_KEY, 0, WORLD_HISTORY_LIMIT - 1);
        if (recentMessages != null) {
            for (Object msg : recentMessages) {
                if (msg != null) {
                    fanoutEngine.sendTo(session, new TextMessage(msg.toString()));
                }
            }
        }
    }

    // 缓存消息（仅用户消息）：一次 Lua 完成 RPUSH + LTRIM + EXPIRE，列表最多保留 50 条
    private void cacheMessage(String message) {
        try {
            redisTemplate.execute(CACHE_MESSAGE_SCRIPT, List.of(WORLD_CHAT_KEY), message);
        } catch (Exception e) {
            log.warn("世界频道历史消息缓存失败: {}", e.getMessage());
        }
    }

    @Override
    public String channel() {
        return "/wss/chat";
    }
}