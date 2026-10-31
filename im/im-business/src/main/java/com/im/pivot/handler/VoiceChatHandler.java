package com.im.pivot.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.UserNodeRegistry;
import com.im.pivot.service.VoiceCallRegistry;
import com.im.pivot.service.DndService;
import com.im.pivot.service.NicknameService;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;

/**
 * 语音通话 WebSocket 信令处理器。
 *
 * <p>三条关键约束：</p>
 * <ol>
 *   <li><b>会话表按 username 单键</b>：旧连接的关闭回调绝不能删掉新连接的注册
 *       （见 {@link #afterConnectionClosed}），否则服务端会误判用户离线。</li>
 *   <li><b>在线判断跨节点</b>：本节点会话优先，其次查 {@link UserNodeRegistry} 的 voice 命名空间，
 *       这样被叫在另一台节点上也能被正确判为在线并投递。</li>
 *   <li><b>通话状态放 Redis</b>：{@link VoiceCallRegistry} 是双方共享的唯一真相，
 *       并用 callId 关联一次通话；振铃超时按 callId 校验，不会因定时器提前触发而漏清理。</li>
 * </ol>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VoiceChatHandler extends TextWebSocketHandler implements WsChannelMonitor {

    /** 振铃超时（秒），需与前端 CALL_TIMEOUT 保持一致 */
    private static final long RING_TIMEOUT_SECONDS = 40L;

    /** 连接被同账号新连接顶替时使用的关闭码，客户端收到后不会自动重连 */
    public static final int CLOSE_SUPERSEDED = 4001;

    private static final String MESSAGE_CALL_REQUEST = "call_request";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    private final UserNodeRegistry userNodeRegistry;
    private final VoiceCallRegistry voiceCallRegistry;
    private final DndService dndService;
    private final NicknameService nicknameService;

    /** 仅本节点的连接；跨节点由 Redis 在线表 + 用户级投递通道解决 */
    private static final Map<String, WebSocketSession> userSessions = new ConcurrentHashMap<>();

    private final ScheduledExecutorService timeoutScheduler =
            Executors.newScheduledThreadPool(1, new TimeoutSchedulerThreadFactory());

    private static final class TimeoutSchedulerThreadFactory implements ThreadFactory {
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "voice-call-timeout");
            thread.setDaemon(true);
            return thread;
        }
    }

    @PostConstruct
    public void registerCrossNodeHandler() {
        redisMessageSubscriber.registerHandler("voice_chat", (msg, raw) -> {
            String targetUser = msg.getTargetUser();
            String payload = msg.getMessagePayload();
            if (targetUser == null || payload == null) return;

            boolean delivered = deliverLocally(targetUser, payload);

            // 跨节点投递 call_request 成功后代主叫节点回执，
            // 否则被叫在别的节点上时，主叫永远等不到 call_ringing
            if (delivered && payload.contains("\"" + MESSAGE_CALL_REQUEST + "\"")) {
                ackRingingToCaller(payload, targetUser);
            } else if (!delivered) {
                log.warn("跨节点语音信令未命中会话: user={}", targetUser);
            }
        });
    }

    private void ackRingingToCaller(String payload, String callee) {
        try {
            JsonNode node = objectMapper.readTree(payload);
            String caller = node.path("from").asText(null);
            String callId = node.path("callId").asText(null);
            if (caller == null) return;
            redisMessagePublisher.publishToUser(
                    "voice_chat", caller, createMessage("call_ringing", callee, null, callId));
        } catch (Exception e) {
            log.warn("回执 call_ringing 失败: {}", e.getMessage());
        }
    }

    @PreDestroy
    public void shutdown() {
        timeoutScheduler.shutdownNow();
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        SessionRegistry.get().register(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username == null) return;

        userNodeRegistry.register(UserNodeRegistry.NAMESPACE_VOICE, username);

        WebSocketSession previous = userSessions.put(username, session);
        if (previous != null && previous != session && previous.isOpen()) {
            // 同账号只保留最新连接：旧连接若继续留在表里会吃掉发给新连接的信令
            try {
                previous.close(new CloseStatus(CLOSE_SUPERSEDED, "superseded by new session"));
            } catch (IOException e) {
                log.debug("关闭旧语音连接失败: {}", e.getMessage());
            }
        }
        log.info("语音通话连接建立: {}", username);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String username = (String) session.getAttributes().get("username");
        if (username == null) return;

        String payload = message.getPayload();
        try {
            JsonNode json = objectMapper.readTree(payload);
            String type = json.path("type").asText("");
            if (type.isEmpty()) return;

            if ("keepalive".equals(type)) {
                reply(session, "{\"type\":\"keepalive_ack\"}");
                // 心跳顺带续期在线表与通话态，进程崩溃后靠 TTL 自动释放
                userNodeRegistry.refresh(UserNodeRegistry.NAMESPACE_VOICE, username);
                voiceCallRegistry.touch(username);
                return;
            }

            JsonNode targetNode = json.get("target");
            String targetUser = targetNode == null || targetNode.isNull() ? null : targetNode.asText();

            switch (type) {
                case MESSAGE_CALL_REQUEST:
                    if (targetUser != null) handleCallRequest(username, targetUser, json);
                    break;
                case "call_response":
                    handleCallResponse(username, targetUser, json);
                    break;
                case "ice_candidate":
                    handleIceCandidate(username, targetUser, json);
                    break;
                case "end_call":
                    handleEndCall(username, targetUser, json);
                    break;
                case "reject_call":
                    handleRejectCall(username, targetUser, json);
                    break;
                default:
                    log.debug("未知语音信令类型: {}", type);
            }
        } catch (Exception e) {
            log.error("处理语音消息错误: payload={}, error={}", payload, e.getMessage());
        }
    }

    private void handleCallRequest(String caller, String callee, JsonNode json) {
        if (callee.equals(caller)) return;

        String incomingCallId = textOrNull(json, "callId");
        String callId = incomingCallId != null ? incomingCallId : UUID.randomUUID().toString();

        boolean calleeOnThisNode = liveSession(callee) != null;
        // 跨节点在线判断：本节点没有会话时，再查 Redis 在线表
        boolean online = calleeOnThisNode
                || userNodeRegistry.lookup(UserNodeRegistry.NAMESPACE_VOICE, callee) != null;

        log.info("语音呼叫: {} -> {} (callId={}, 同节点={}, 在线={})",
                caller, callee, callId, calleeOnThisNode, online);

        if (!online) {
            // 勿扰用户主动断开了常驻语音连接，在线表里等同离线；
            // 用勿扰状态区分「刻意不接」与「真的没登录」，主叫文案随之不同
            if (dndService.isDnd(callee)) {
                sendMessage(caller, createMessage("user_dnd", callee, null, callId));
                log.info("被叫勿扰中，直接拒绝呼叫: {} -> {} (callId={})", caller, callee, callId);
            } else {
                sendMessage(caller, createMessage("user_offline", callee, null, callId));
            }
            return;
        }

        // 主叫已有通话：振铃残留直接自愈；已在通话中（另一台设备/另一个窗口）则拒绝本次拨号，
        // 绝不能打断他正在进行的通话
        VoiceCallRegistry.Call stale = voiceCallRegistry.currentCall(caller);
        if (stale != null) {
            if (stale.isRinging()) {
                voiceCallRegistry.end(stale);
            } else {
                sendMessage(caller, createMessage("end_call", callee, null, callId));
                log.info("主叫已在通话中，拒绝本次拨号: caller={}, callId={}", caller, callId);
                return;
            }
        }

        // 被叫忙判断：对端已不在线说明是脏数据（多半是对方进程崩溃留下的），就地自愈，
        // 否则用户会被一条残留记录锁死在「忙」状态直到 TTL 过期
        VoiceCallRegistry.Call calleeCall = voiceCallRegistry.currentCall(callee);
        if (calleeCall != null) {
            String calleePeer = calleeCall.peerOf(callee);
            boolean peerOnline = liveSession(calleePeer) != null
                    || userNodeRegistry.lookup(UserNodeRegistry.NAMESPACE_VOICE, calleePeer) != null;
            if (!peerOnline) {
                voiceCallRegistry.end(calleeCall);
                calleeCall = null;
            }
        }
        if (calleeCall != null) {
            // 三种占用状态给主叫不同的提示，避免「对方正在响铃」也被说成「正在通话中」
            // calling：对方正在呼叫别人；ringing：对方正在振铃；busy：对方已接通
            String reason;
            if (calleeCall.isEstablished()) {
                reason = "busy";
            } else if (callee.equals(calleeCall.caller())) {
                reason = "calling";
            } else {
                reason = "ringing";
            }
            ObjectNode busyData = objectMapper.createObjectNode().put("reason", reason);
            sendMessage(caller, createMessage("user_busy", callee, busyData, callId));
            log.info("被叫忙，拒绝呼叫: {} -> {} (callId={}, 对方通话中={}, reason={})",
                    caller, callee, callId, calleeCall.callId(), reason);
            return;
        }

        int created = voiceCallRegistry.tryCreate(callId, caller, callee);
        if (created == 2) {
            // 主叫索引刚被判定为脏数据，重试一次
            VoiceCallRegistry.Call current = voiceCallRegistry.currentCall(caller);
            if (current != null) voiceCallRegistry.end(current);
            created = voiceCallRegistry.tryCreate(callId, caller, callee);
        }
        if (created != 1) {
            sendMessage(caller, createMessage("user_busy", callee, null, callId));
            return;
        }

        String forward = createMessage(MESSAGE_CALL_REQUEST, caller, json.get("offer"), callId);
        boolean deliveredLocally = calleeOnThisNode && deliverLocally(callee, forward);
        if (!deliveredLocally) {
            // 被叫在别的节点：交给 Redis，由持有该用户的节点投递并回执
            try {
                redisMessagePublisher.publishToUser("voice_chat", callee, forward);
            } catch (Exception e) {
                log.warn("转发语音呼叫失败: {} -> {}, error={}", caller, callee, e.getMessage());
            }
        }

        if (deliveredLocally) {
            // 投递回执：主叫据此区分「对方在振铃」与「消息掉进黑洞」
            sendMessage(caller, createMessage("call_ringing", callee, null, callId));
        }

        timeoutScheduler.schedule(() -> onRingTimeout(callId), RING_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * 振铃超时。以 Redis 中的通话状态为准：只要已被接听/拒绝/替换，状态就不是 RINGING，
     * 任务直接放弃，不存在「条件不满足导致状态永久残留」的漏洞。
     */
    private void onRingTimeout(String callId) {
        try {
            VoiceCallRegistry.Call call = voiceCallRegistry.get(callId);
            if (call == null || !call.isRinging()) return;
            sendMessage(call.caller(), createMessage("no_response", call.callee(), null, callId));
            sendMessage(call.callee(), createMessage("call_timeout", call.caller(), null, callId));
            voiceCallRegistry.end(call);
            log.info("语音呼叫超时: {} -> {} (callId={})", call.caller(), call.callee(), callId);
        } catch (Exception e) {
            log.warn("处理通话超时错误: {}", e.getMessage());
        }
    }

    private void handleCallResponse(String responder, String targetUser, JsonNode json) {
        boolean accepted = json.path("accepted").asBoolean(false);
        String callIdFromMsg = textOrNull(json, "callId");
        JsonNode answer = json.get("answer");

        VoiceCallRegistry.Call call = resolveCall(responder, json);

        if (call == null) {
            // 这里绝不能用「responder 的当前通话」兜底：B 正在和 C 通话时拒接 A 的来电，
            // 若拿 B 的当前通话去解析，会把拒绝/挂断错发给 C，直接打断另一个正常通话。
            if (accepted) {
                // 接听到达时通话已过期（多半是超时后才点接听），让接听方回到空闲
                sendMessage(responder, createMessage("end_call", targetUser, null, callIdFromMsg));
                log.info("接听到达时通话已不存在: responder={}, callId={}", responder, callIdFromMsg);
            } else if (targetUser != null) {
                sendMessage(targetUser, createMessage("user_busy", responder, null, callIdFromMsg));
                log.info("拒接/占线: {} -> {} (callId={})", responder, targetUser, callIdFromMsg);
            }
            return;
        }

        String peer = call.peerOf(responder);
        String callId = call.callId();

        if (accepted && answer != null && !answer.isNull()) {
            voiceCallRegistry.markEstablished(call);
            sendMessage(peer, createMessage("call_response", responder, answer, callId));
            log.info("语音接通: {} <-> {} (callId={})", call.caller(), call.callee(), callId);
        } else {
            // 拒接原因（dnd / busy / no_mic）透传给主叫，文案可据此区分
            ObjectNode rejectData = objectMapper.createObjectNode();
            JsonNode reasonNode = json.path("reason");
            if (!reasonNode.isMissingNode() && !reasonNode.isNull()) {
                rejectData.put("reason", reasonNode.asText());
            }
            sendMessage(peer, createMessage("call_rejected", responder, rejectData, callId));
            voiceCallRegistry.end(call);
        }
    }

    private void handleIceCandidate(String sender, String targetUser, JsonNode json) {
        VoiceCallRegistry.Call call = resolveCall(sender, json);
        String peer = call != null ? call.peerOf(sender) : targetUser;
        String callId = call != null ? call.callId() : textOrNull(json, "callId");
        if (peer == null) return;
        sendMessage(peer, createMessage("ice_candidate", sender, json.get("candidate"), callId));
    }

    private void handleEndCall(String sender, String targetUser, JsonNode json) {
        VoiceCallRegistry.Call call = resolveCall(sender, json);
        String peer = call != null ? call.peerOf(sender) : targetUser;
        String callId = call != null ? call.callId() : textOrNull(json, "callId");
        if (peer != null) {
            sendMessage(peer, createMessage("end_call", sender, null, callId));
        }
        if (call != null) {
            voiceCallRegistry.end(call);
        }
    }

    private void handleRejectCall(String sender, String targetUser, JsonNode json) {
        VoiceCallRegistry.Call call = resolveCall(sender, json);
        String peer = call != null ? call.peerOf(sender) : targetUser;
        String callId = call != null ? call.callId() : textOrNull(json, "callId");
        if (peer != null) {
            sendMessage(peer, createMessage("call_rejected", sender, null, callId));
        }
        if (call != null) {
            voiceCallRegistry.end(call);
        }
    }

    /**
     * 解析本次通话。
     *
     * <p>信令里带了 callId 时严格按它查：查不到就是查不到，绝不用「发送者的当前通话」兜底——
     * 否则一个过期或串号的 callId 会把信令投递到发送者正在进行的另一通电话上。
     * 只有信令完全没带 callId（老客户端）才回落到当前通话。</p>
     */
    private VoiceCallRegistry.Call resolveCall(String user, JsonNode json) {
        String callId = textOrNull(json, "callId");
        if (callId != null) {
            VoiceCallRegistry.Call call = voiceCallRegistry.get(callId);
            if (call == null) return null;
            if (!call.involves(user)) {
                log.warn("丢弃非参与方的语音信令: user={}, callId={}", user, callId);
                return null;
            }
            return call;
        }
        return voiceCallRegistry.currentCall(user);
    }

    private WebSocketSession liveSession(String username) {
        WebSocketSession session = userSessions.get(username);
        if (session != null && !session.isOpen()) {
            // 半开残留：清掉它，避免「以为在线、消息却发进黑洞」
            userSessions.remove(username, session);
            return null;
        }
        return session;
    }

    private String createMessage(String type, String from, JsonNode data, String callId) {
        ObjectNode message = objectMapper.createObjectNode();
        message.put("type", type);
        message.put("from", from);
        // 来电/邀请横幅展示昵称；from 仍是账户号，用于回拨与信令路由
        message.put("fromNickname", nicknameService.of(from));
        if (callId != null && !callId.isBlank()) {
            message.put("callId", callId);
        }
        if (data != null) {
            message.set("data", data);
        }
        return message.toString();
    }

    private String textOrNull(JsonNode json, String field) {
        JsonNode node = json.get(field);
        if (node == null || node.isNull()) return null;
        String value = node.asText();
        return value == null || value.isBlank() ? null : value;
    }

    /** 直接回写当前连接（心跳回执等） */
    private void reply(WebSocketSession session, String message) {
        try {
            synchronized (session) {
                session.sendMessage(new TextMessage(message));
            }
        } catch (Exception ignored) {
        }
    }

    /** 仅投递到本节点会话，不经过 Redis */
    private boolean deliverLocally(String username, String message) {
        WebSocketSession session = userSessions.get(username);
        if (session == null || !session.isOpen()) return false;
        try {
            synchronized (session) {
                session.sendMessage(new TextMessage(message));
            }
            return true;
        } catch (Exception e) {
            log.warn("语音信令本地发送失败: user={}, error={}", username, e.getMessage());
            userSessions.remove(username, session);
            return false;
        }
    }

    /**
     * 投递信令：本节点直接发；不在本节点则交给 Redis 路由到目标所在节点。
     *
     * @return true 表示本地已发出或已交由 Redis 转发；false 表示两边都失败
     */
    private boolean sendMessage(String username, String message) {
        if (username == null) return false;
        if (deliverLocally(username, message)) return true;
        try {
            redisMessagePublisher.publishToUser("voice_chat", username, message);
            return true;
        } catch (Exception e) {
            log.warn("语音信令跨节点转发失败: user={}, error={}", username, e.getMessage());
            return false;
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        SessionRegistry.get().unregister(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username == null) return;

        // 只有「被关闭的正是当前在册的那条连接」才允许收尾。
        // 否则重连场景下旧连接的关闭回调会把新连接一起删掉，服务端随即认为用户离线。
        boolean removed = userSessions.remove(username, session);
        if (!removed) {
            log.debug("语音通话旧连接关闭，保留新连接: {}", username);
            return;
        }

        userNodeRegistry.unregister(UserNodeRegistry.NAMESPACE_VOICE, username);

        VoiceCallRegistry.Call call = voiceCallRegistry.currentCall(username);
        if (call != null) {
            String peer = call.peerOf(username);
            if (peer != null) {
                sendMessage(peer, createMessage("end_call", username, null, call.callId()));
            }
            voiceCallRegistry.end(call);
        }
        log.info("语音通话连接关闭: {}", username);
    }

    @Override
    public String channel() {
        return "/wss/voice-chat";
    }
}
