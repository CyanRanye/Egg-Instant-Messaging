package com.im.pivot.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 远程控屏 WebSocket 信令处理器
 * 独立模块，负责好友间远程控制连接的建立、WebRTC 信令中转、控制状态管理
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RemoteControlHandler extends TextWebSocketHandler implements WsChannelMonitor {
    private final ObjectMapper objectMapper = new ObjectMapper();
    // 所有在线用户的 WebSocket 会话
    private static final Map<String, WebSocketSession> userSessions = new ConcurrentHashMap<>();
    // 控制配对关系: controller <-> target
    private static final Map<String, String> controlPairs = new ConcurrentHashMap<>();
    // 记录谁在控制谁: controller -> target
    private static final Map<String, String> controllerToTarget = new ConcurrentHashMap<>();
    // 记录被谁控制: target -> controller
    private static final Map<String, String> targetToController = new ConcurrentHashMap<>();
    /**
     * 跨节点配对关系：rc:pair:{username} -> 对端用户名。
     * 本地 Map 只覆盖“本节点处理的请求/响应”，多节点部署时另一端可能落在别的节点，
     * 因此配对关系必须写进 Redis，否则 control_end / 连接关闭时找不到对端、无法通知。
     */
    private static final String PAIR_KEY_PREFIX = "rc:pair:";
    private static final Duration PAIR_TTL = Duration.ofHours(2);
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    private final RedisTemplate<String, Object> redisTemplate;
    private final NicknameService nicknameService;

    @PostConstruct
    public void registerCrossNodeHandler() {
        redisMessageSubscriber.registerHandler("remote_control", (msg, raw) -> {
            String targetUser = msg.getTargetUser();
            String payload = msg.getMessagePayload();
            if (targetUser == null || payload == null) return;
            WebSocketSession session = userSessions.get(targetUser);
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
    public void afterConnectionEstablished(WebSocketSession session) {
        SessionRegistry.get().register(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username != null) {
            userSessions.put(username, session);
            log.info("远程控屏连接建立: {}", username);
        }
    }

    @Override
    public String channel() {
        return "/wss/remote-control";
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String username = (String) session.getAttributes().get("username");
        if (username == null) return;

        String payload = message.getPayload();

        // 应用层保活帧：前端 wsHeartbeat 用纯文本 __ping__ 保活（Tomcat 10 分钟空闲超时），
        // 不走 JSON 解析，避免每 8 分钟刷一条 “处理远程控屏消息错误”
        if ("__ping__".equals(payload)) {
            try {
                synchronized (session) {
                    if (session.isOpen()) {
                        session.sendMessage(new TextMessage("{\"type\":\"pong\"}"));
                    }
                }
            } catch (IOException ignored) {
            }
            return;
        }

        try {
            JsonNode json = objectMapper.readTree(payload);
            String type = json.get("type").asText();

            switch (type) {
                case "control_request":
                    handleControlRequest(username, json);
                    break;
                case "control_response":
                    handleControlResponse(username, json);
                    break;
                case "control_end":
                    handleControlEnd(username, json);
                    break;
                case "offer":
                case "answer":
                case "ice_candidate":
                case "request_offer":
                    forwardMessage(username, json);
                    break;
                case "keepalive":
                    // 心跳，不做处理
                    break;
                default:
                    log.error("未知的远程控屏消息类型: {}", type);
            }
        } catch (Exception e) {
            log.error("处理远程控屏消息错误: {}", e.getMessage(), e);
        }
    }

    /**
     * 处理控制请求
     * 控制端 -> 服务器 -> 被控端
     */
    private void handleControlRequest(String controller, JsonNode json) throws IOException {
        String target = json.get("target").asText();

        // 检查被控端是否在线
        if (!userSessions.containsKey(target)) {
            sendMessage(controller, createMsg("control_error", null)
                    .put("reason", "对方未连接服务器"));
            return;
        }

        // 检查被控端是否正在被其他人控制（本地优先，跨节点查 Redis 配对）
        String currentController = targetToController.get(target);
        if (currentController == null) currentController = peerOf(target);
        if (currentController != null) {
            sendMessage(controller, createMsg("control_error", null)
                    .put("reason", "对方正在被 " + currentController + " 控制"));
            return;
        }

        // 检查自己是否正在控制别人
        if (controllerToTarget.containsKey(controller)) {
            sendMessage(controller, createMsg("control_error", null)
                    .put("reason", "你正在控制其他人，请先结束当前控制"));
            return;
        }

        // 转发控制请求给被控端
        ObjectNode requestMsg = createMsg("control_request", controller);
        requestMsg.put("from", controller);
        sendMessage(target, requestMsg);
    }

    /**
     * 处理控制响应
     * 被控端 -> 服务器 -> 控制端
     */
    private void handleControlResponse(String target, JsonNode json) throws IOException {
        boolean accepted = json.get("accepted").asBoolean();
        String controller = json.get("target").asText();

        if (accepted) {
            // 建立控制配对
            controlPairs.put(controller, target);
            controlPairs.put(target, controller);
            controllerToTarget.put(controller, target);
            targetToController.put(target, controller);
            // 配对关系写入 Redis，让另一个节点也能在 control_end / 连接关闭时找到对端
            rememberPair(controller, target);

            sendMessage(controller, createMsg("control_accepted", target));
        } else {
            sendMessage(controller, createMsg("control_rejected", target));
        }
    }

    /**
     * 处理控制结束
     */
    private void handleControlEnd(String username, JsonNode json) throws IOException {
        String reason = json.has("reason") ? json.get("reason").asText() : "";
        // 本地 Map 优先，跨节点回落到 Redis 配对；两者都没有才认为没有会话
        String peer = peerOf(username);
        if (peer == null) return;

        ObjectNode msg = createMsg("control_end", username);
        if (!reason.isEmpty()) {
            msg.put("reason", reason);
        }
        sendMessage(peer, msg);
        cleanupPair(username, peer);
    }

    /**
     * 转发 WebRTC 信令到目标用户
     */
    private void forwardMessage(String sender, JsonNode json) throws IOException {
        String target = json.get("target").asText();
        String type = json.get("type").asText();

        ObjectNode forwardMsg = createMsg(type, sender);
        if (json.has("sdp")) {
            forwardMsg.put("sdp", json.get("sdp").asText());
        }
        if (json.has("candidate")) {
            forwardMsg.set("candidate", json.get("candidate"));
        }
        if (json.has("screenWidth")) {
            forwardMsg.put("screenWidth", json.get("screenWidth").asInt());
        }
        if (json.has("screenHeight")) {
            forwardMsg.put("screenHeight", json.get("screenHeight").asInt());
        }
        String forwardJson = forwardMsg.toString();

        // 本地转发
        WebSocketSession targetSession = userSessions.get(target);
        if (targetSession != null && targetSession.isOpen()) {
            targetSession.sendMessage(new TextMessage(forwardJson));
        }
        // 跨节点转发
        redisMessagePublisher.publishToUser("remote_control", target, forwardJson);
    }

    /**
     * 清理配对关系（本地 Map + Redis）
     */
    private void cleanupPair(String user1, String user2) {
        controlPairs.remove(user1);
        controlPairs.remove(user2);
        controllerToTarget.remove(user1);
        controllerToTarget.remove(user2);
        targetToController.remove(user1);
        targetToController.remove(user2);
        forgetPair(user1, user2);
    }

    /** 把配对关系写入 Redis（双向），供其他节点查询 */
    private void rememberPair(String user1, String user2) {
        try {
            redisTemplate.opsForValue().set(PAIR_KEY_PREFIX + user1, user2, PAIR_TTL);
            redisTemplate.opsForValue().set(PAIR_KEY_PREFIX + user2, user1, PAIR_TTL);
        } catch (Exception e) {
            log.warn("远程控屏配对写入 Redis 失败: {}", e.getMessage());
        }
    }

    /** 查询某用户的对端：本地 Map 优先，跨节点回落到 Redis */
    private String peerOf(String username) {
        if (username == null) return null;
        String peer = controllerToTarget.get(username);
        if (peer == null) peer = targetToController.get(username);
        if (peer != null) return peer;
        try {
            Object value = redisTemplate.opsForValue().get(PAIR_KEY_PREFIX + username);
            return value == null ? null : value.toString();
        } catch (Exception e) {
            log.warn("远程控屏配对读取 Redis 失败: {}", e.getMessage());
            return null;
        }
    }

    /** 删除 Redis 中的双向配对关系 */
    private void forgetPair(String user1, String user2) {
        try {
            redisTemplate.delete(PAIR_KEY_PREFIX + user1);
            redisTemplate.delete(PAIR_KEY_PREFIX + user2);
        } catch (Exception e) {
            log.warn("远程控屏配对清理 Redis 失败: {}", e.getMessage());
        }
    }

    private ObjectNode createMsg(String type, String from) {
        ObjectNode msg = objectMapper.createObjectNode();
        msg.put("type", type);
        if (from != null) {
            msg.put("from", from);
            msg.put("fromNickname", nicknameService.of(from));
        }
        return msg;
    }

    private void sendMessage(String username, ObjectNode msg) throws IOException {
        // 本地发送
        WebSocketSession session = userSessions.get(username);
        if (session != null && session.isOpen()) {
            session.sendMessage(new TextMessage(msg.toString()));
        }
        // 跨节点转发
        redisMessagePublisher.publishToUser("remote_control", username, msg.toString());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws IOException {
        SessionRegistry.get().unregister(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username == null) return;

        userSessions.remove(username);

        // 清理控制关系：本地 Map 优先，跨节点回落到 Redis 配对
        String peer = peerOf(username);
        if (peer != null) {
            sendMessage(peer, createMsg("control_end", username).put("reason", "对方已断开连接"));
            cleanupPair(username, peer);
        }

        log.info("远程控屏连接关闭: {}", username);
    }
}