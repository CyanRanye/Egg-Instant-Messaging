package com.im.pivot.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.io.IOException;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;

/**
 * 语音通话 WebSocket 信令处理器
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VoiceChatHandler extends TextWebSocketHandler implements WsChannelMonitor {
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    private static final Map<String, WebSocketSession> userSessions = new ConcurrentHashMap<>();
    private static final Map<String, String> callPairs = new ConcurrentHashMap<>();
    private static final Map<String, Long> callStartTimes = new ConcurrentHashMap<>();
    private static final Map<String, CallState> callStates = new ConcurrentHashMap<>();


    private enum CallState {
        RINGING,
        ESTABLISHED
    }

    @PostConstruct
    public void registerCrossNodeHandler() {
        redisMessageSubscriber.registerHandler("voice_chat", (msg, raw) -> {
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
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        SessionRegistry.get().register(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username != null) {
            userSessions.put(username, session);
            log.info("语音通话连接建立: {}", username);
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String username = (String) session.getAttributes().get("username");
        if (username == null) return;

        String payload = message.getPayload();
        log.info("收到语音消息: {}", payload);

        try {
            JsonNode json = objectMapper.readTree(payload);
            String type = json.get("type").asText();
            String targetUser = json.get("target").asText();

            switch (type) {
                case "call_request":
                    handleCallRequest(username, targetUser, json);
                    break;
                case "call_response":
                    handleCallResponse(username, targetUser, json);
                    break;
                case "ice_candidate":
                    handleIceCandidate(username, targetUser, json);
                    break;
                case "end_call":
                    handleEndCall(username, targetUser);
                    break;
                case "reject_call":
                    handleRejectCall(username, targetUser);
                    break;
            }
        } catch (Exception e) {
            System.err.println("处理语音消息错误: " + e.getMessage());
        }
    }

    private void handleCallRequest(String caller, String callee, JsonNode json) throws IOException {
        // 检查被叫方是否在线
        if (!userSessions.containsKey(callee)) {
            sendMessage(caller, createMessage("user_offline", callee, null));
            return;
        }

        // 检查被叫方是否在通话中
        if (callPairs.containsKey(callee)) {
            sendMessage(caller, createMessage("user_busy", callee, null));
            return;
        }

        callPairs.put(caller, callee);
        callPairs.put(callee, caller);
        callStartTimes.put(callee, System.currentTimeMillis());
        callStates.put(callee, CallState.RINGING);

        // 转发呼叫请求
        sendMessage(callee, createMessage("call_request", caller, json.get("offer")));

        // 设置40秒超时检查
        Timer timeoutTimer = new Timer();
        timeoutTimer.schedule(new TimerTask() {
            @Override
            public void run() {
                try {
                    Long startTime = callStartTimes.get(callee);
                    CallState state = callStates.get(callee);
                    if (startTime != null && state == CallState.RINGING) {
                        if (System.currentTimeMillis() - startTime >= 40000) {
                            // 通知双方通话已超时
                            sendMessage(caller, createMessage("no_response", callee, null));
                            sendMessage(callee, createMessage("call_timeout", caller, null));
                            cleanupCall(caller, callee);
                        }
                    }
                } catch (Exception e) {
                    System.err.println("处理通话超时错误: " + e.getMessage());
                } finally {
                    timeoutTimer.cancel();
                }
            }
        }, 40000);
    }

    private void handleCallResponse(String responder, String target, JsonNode json) throws IOException {
        JsonNode answer = json.has("answer") ? json.get("answer") : null;
        boolean accepted = json.get("accepted").asBoolean();

        if (accepted && answer != null) {
            callStates.put(responder, CallState.ESTABLISHED);
            sendMessage(target, createMessage("call_response", responder, answer));
        } else {
            sendMessage(target, createMessage("call_rejected", responder, null));
            cleanupCall(responder, target);
        }
    }

    private void handleIceCandidate(String sender, String target, JsonNode json) throws IOException {
        sendMessage(target, createMessage("ice_candidate", sender, json.get("candidate")));
    }

    private void handleEndCall(String sender, String target) throws IOException {
        sendMessage(target, createMessage("end_call", sender, null));
        cleanupCall(sender, target);
    }

    private void handleRejectCall(String sender, String target) throws IOException {
        sendMessage(target, createMessage("call_rejected", sender, null));
        cleanupCall(sender, target);
    }

    private void cleanupCall(String user1, String user2) {
        callPairs.remove(user1);
        callPairs.remove(user2);
        callStartTimes.remove(user1);
        callStartTimes.remove(user2);
        callStates.remove(user1);
        callStates.remove(user2);
    }

    private String createMessage(String type, String from, JsonNode data) {
        ObjectNode message = objectMapper.createObjectNode();
        message.put("type", type);
        message.put("from", from);
        if (data != null) {
            message.set("data", data);
        }
        return message.toString();
    }

    private void sendMessage(String username, String message) throws IOException {
        // 本地发送
        WebSocketSession session = userSessions.get(username);
        if (session != null && session.isOpen()) {
            session.sendMessage(new TextMessage(message));
        }
        // 跨节点转发
        redisMessagePublisher.publishToUser("voice_chat", username, message);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        SessionRegistry.get().unregister(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username != null) {
            userSessions.remove(username);
            String partner = callPairs.get(username);
            if (partner != null) {
                sendMessage(partner, createMessage("end_call", username, null));
                cleanupCall(username, partner);
            }
            log.info("语音通话连接关闭: {}", username);
        }
    }

    @Override
    public String channel() {
        return "/wss/voice-chat";
    }
}