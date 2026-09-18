package com.im.pivot.handler;

import com.im.pivot.service.MatchService;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.SensitiveWordService;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 匿名聊天 WebSocket 信令处理器
 * 独立模块，负责匿名用户之间的匹配、消息转发、断开连接等
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AnonymousChatHandler extends TextWebSocketHandler implements WsChannelMonitor {
    private final MatchService matchService;
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    private final IpRegionService ipRegionService;
    private final SensitiveWordService sensitiveWordService;
    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    /** 国内省级行政区（简称，含港澳台）；不在此集合内视为海外用户 */
    private static final Set<String> DOMESTIC_REGIONS = Set.of(
            "北京", "天津", "河北", "山西", "内蒙古", "辽宁", "吉林", "黑龙江",
            "上海", "江苏", "浙江", "安徽", "福建", "江西", "山东", "河南",
            "湖北", "湖南", "广东", "广西", "海南", "重庆", "四川", "贵州",
            "云南", "西藏", "陕西", "甘肃", "青海", "宁夏", "新疆",
            "中国台湾", "中国香港", "中国澳门");

    @PostConstruct
    public void registerCrossNodeHandler() {
        redisMessageSubscriber.registerHandler("anonymous_chat", (msg, raw) -> {
            String targetUser = msg.getTargetUser();
            String payload = msg.getMessagePayload();
            if (targetUser == null || payload == null) return;
            WebSocketSession session = sessions.get(targetUser);
            if (session != null && session.isOpen()) {
                try {
                    synchronized (session) {
                        session.sendMessage(new TextMessage(payload));
                    }
                } catch (IOException ignored) {}
            }
        });
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        SessionRegistry.get().register(channel(), session);
        String userId = session.getId();
        sessions.put(userId, session);

        // 解析用户属地与地区匹配期望（?expectRegion=广东，URL 编码）
        String region = ipRegionService.getByIp((String) session.getAttributes().get("ip"));
        String expectRegion = extractExpectRegion(session);
        // 海外用户（属地不在国内省级集合）只能随机匹配，忽略定向期望
        if (expectRegion != null && !expectRegion.isBlank() && !DOMESTIC_REGIONS.contains(region)) {
            log.info("[匿名匹配] 海外用户({}) 忽略定向期望: {}", region, expectRegion);
            expectRegion = null;
        }

        // 加入匹配池
        String matchedUserId = matchService.addToMatchingPool(userId, region, expectRegion);

        if (matchedUserId != null) {
            // 双方 IP 属地（握手时已存入 session attributes；匹配池为 JVM 内存，双方必在同节点）
            WebSocketSession matchedSession = sessions.get(matchedUserId);
            String matchedRegion = matchedSession != null
                    ? ipRegionService.getByIp((String) matchedSession.getAttributes().get("ip"))
                    : null;

            // 先发属地（先于 MATCHED 到达，前端在匹配成功提示中展示对方属地）
            if (matchedRegion != null && !matchedRegion.isBlank()) {
                sendMessage(userId, "PARTNER_REGION:" + matchedRegion);
            }
            if (region != null && !region.isBlank()) {
                sendMessage(matchedUserId, "PARTNER_REGION:" + region);
            }

            // 通知双方匹配成功
            sendMessage(userId, "MATCHED");
            sendMessage(matchedUserId, "MATCHED");
        } else {
            sendMessage(userId, "WAITING");
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String userId = session.getId();
        String matchedUserId = matchService.getMatchedUser(userId);

        if (matchedUserId != null && sessions.containsKey(matchedUserId)) {
            // 敏感词过滤后再转发给对方
            String content = message.getPayload() == null ? "" : sensitiveWordService.filter(message.getPayload());
            sendMessage(matchedUserId, "MESSAGE:" + content);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        SessionRegistry.get().unregister(channel(), session);
        String userId = session.getId();
        sessions.remove(userId);

        // 处理断开连接
        String matchedUserId = matchService.getMatchedUser(userId);
        if (matchedUserId != null) {
            matchService.disconnectUser(userId);
            if (sessions.containsKey(matchedUserId)) {
                sendMessage(matchedUserId, "PARTNER_DISCONNECTED");
            }
        } else {
            matchService.removeFromMatchingPool(userId);
        }
    }

    private void sendMessage(String userId, String message) throws IOException {
        // 本地发送
        WebSocketSession session = sessions.get(userId);
        if (session != null && session.isOpen()) {
            session.sendMessage(new TextMessage(message));
        }
        // 跨节点转发
        redisMessagePublisher.publishToUser("anonymous_chat", userId, message);
    }

    /** 从握手 URL query 中解析 expectRegion（URL 解码）；未携带返回 null */
    private String extractExpectRegion(WebSocketSession session) {
        try {
            URI uri = session.getUri();
            if (uri == null) return null;
            String query = uri.getQuery();
            if (query == null) return null;
            for (String pair : query.split("&")) {
                int idx = pair.indexOf('=');
                if (idx <= 0) continue;
                String key = pair.substring(0, idx);
                if ("expectRegion".equals(key)) {
                    return URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                }
            }
        } catch (Exception e) {
            log.warn("[匿名匹配] 解析 expectRegion 失败: {}", e.getMessage());
        }
        return null;
    }

    @Override
    public String channel() {
        return "/wss/anonymous-chat";
    }
}