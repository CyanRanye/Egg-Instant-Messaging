package com.im.pivot.handler;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.config.SnowflakeIdGenerator;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.repository.GroupMemberRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 密聊专属 WSS 端点：{@code /wss/secret-chat}。
 *
 * <p>设计要点（与私聊的关键差异）：</p>
 * <ul>
 *   <li><b>不落库、不走 MQ</b>：消息只写 Redis 且 30 秒 TTL，到期物理删除。</li>
 *   <li><b>只有双方在线才能聊</b>：发起时校验目标账号在线（OnlineUserService）且已注册密聊节点路由
 *       （接收模式非 none 才会接入密聊端点并注册路由）。目标离线直接拒绝发起，不排队、不补发。</li>
 *   <li><b>隐私拦截</b>：勿扰(DND) 与「不接收任何密聊」(receiveMode=none) 都会在发起阶段拦截。</li>
 *   <li><b>会话级断开</b>：任一方主动 end，删除会话与全部消息 key，并通知对端。</li>
 *   <li><b>账号级下线清理</b>：某用户最后一条密聊连接关闭时，删除其全部会话/消息 key，
 *       并通知所有对端会话已结束——对端前端据此断开自己的会话列表条目。</li>
 * </ul>
 *
 * <p>客户端协议（JSON 帧）：</p>
 * <ul>
 *   <li>{@code {"type":"start","target":"bob","clientId":"..."}} 发起会话</li>
 *   <li>{@code {"type":"message","sessionId":"...","content":"...","clientId":"..."}} 发送消息</li>
 *   <li>{@code {"type":"end","sessionId":"..."}} 主动断开</li>
 * </ul>
 * 服务端下行帧：{@code session_started / secret_message / session_ended / error}。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SecretChatHandler extends TextWebSocketHandler implements WsChannelMonitor {

    public static final String CHANNEL = "/wss/secret-chat";

    /** 同一用户允许多条连接（页面 + 弹窗监听），投递时全部推送。 */
    private final Map<String, Set<WebSocketSession>> activeSessions = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final SecretChatStore store;
    private final SecretChatPreferenceService preferenceService;
    private final SecretChatDeliveryPublisher deliveryPublisher;
    private final UserNodeRegistry userNodeRegistry;
    private final NodeIdentity nodeIdentity;
    private final OnlineUserService onlineUserService;
    private final DndService dndService;
    private final ContactRelationCache contactRelationCache;
    private final GroupMemberRepository groupMemberRepository;
    private final UserRepository userRepository;
    private final SnowflakeIdGenerator idGenerator;
    private final NicknameService nicknameService;

    @Override
    public String channel() {
        return CHANNEL;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        SessionRegistry.get().register(CHANNEL, session);
        String username = (String) session.getAttributes().get("username");
        if (username == null) {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason("未认证"));
            return;
        }
        // 接收模式为 none 的用户不该连上来（前端不会连）；服务端再挡一层，防直连绕过。
        if (preferenceService.isNone(username)) {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason("已关闭密聊接收"));
            return;
        }
        activeSessions.computeIfAbsent(username, k -> ConcurrentHashMap.newKeySet()).add(session);
        // 注册密聊节点路由：只有真正接入密聊端点的用户才可被发起
        userNodeRegistry.register(SecretChatDeliveryPublisher.NAMESPACE, username);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String sender = (String) session.getAttributes().get("username");
        if (sender == null) {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason("未认证"));
            return;
        }
        Map<String, Object> payload;
        try {
            payload = objectMapper.readValue(message.getPayload(), new TypeReference<>() {});
        } catch (Exception e) {
            sendError(session, null, "BAD_REQUEST", "非法的消息格式", null);
            return;
        }
        Object typeObj = payload.get("type");
        if (typeObj == null) {
            return;
        }
        String type = typeObj.toString();
        try {
            switch (type) {
                case "start" -> handleStart(session, sender, payload);
                case "message" -> handleMessage(session, sender, payload);
                case "end" -> handleEnd(session, sender, payload);
                default -> sendError(session, payload.get("clientId"), "BAD_REQUEST", "未知的消息类型", null);
            }
        } catch (Exception e) {
            log.warn("处理密聊消息失败: type={}, sender={}, error={}", type, sender, e.getMessage());
            sendError(session, payload.get("clientId"), "BAD_REQUEST", "处理失败", null);
        }
    }

    /** 发起会话：校验目标可接收后创建会话并通知双方。 */
    private void handleStart(WebSocketSession session, String sender, Map<String, Object> payload) {
        Object clientId = payload.get("clientId");
        String target = payload.get("target") == null ? null : payload.get("target").toString();
        if (target == null || target.isBlank() || target.equals(sender)) {
            sendError(session, clientId, "BAD_REQUEST", "无效的密聊对象", null);
            return;
        }
        if (!userRepository.findByUsername(target).isPresent()) {
            sendError(session, clientId, "BAD_REQUEST", "用户不存在", null);
            return;
        }
        if (!onlineUserService.isUserOnline(target)) {
            sendError(session, clientId, "PEER_SECRET_OFFLINE", "对方密聊不在线", null);
            return;
        }
        String targetNode = userNodeRegistry.lookup(SecretChatDeliveryPublisher.NAMESPACE, target);
        if (targetNode == null || targetNode.isBlank()) {
            // 对方在线但密聊端点没有接入（未开启接收 / 端点已断开）时统一按密聊离线提示
            sendError(session, clientId, "PEER_SECRET_OFFLINE", "对方密聊不在线", null);
            return;
        }
        if (dndService.isDnd(target)) {
            sendError(session, clientId, "BAD_REQUEST", "对方处于勿扰模式，无法发起密聊", null);
            return;
        }
        SecretChatPreferenceService.Pref targetPref = preferenceService.get(target);
        if (targetPref.isNone()) {
            sendError(session, clientId, "BAD_REQUEST", "对方不接收任何密聊", null);
            return;
        }
        // 接收模式为「只接收好友」时，发起方必须是对方好友
        if (targetPref.isFriendsOnly() && !contactRelationCache.isContact(sender, target)) {
            sendError(session, clientId, "BAD_REQUEST", "对方仅接收好友发起的密聊", null);
            return;
        }
        // 发起方与对方必须是好友或同群成员
        if (!contactRelationCache.isContact(sender, target) && !shareAnyGroup(sender, target)) {
            sendError(session, clientId, "BAD_REQUEST", "你们不是好友，也不在同一个群", null);
            return;
        }

        SecretChatStore.Session existing = store.findBetween(sender, target);
        if (existing != null) {
            pushSessionStarted(sender, target, existing.id(), true);
            notifyPeerStarted(target, sender, existing.id(), false);
            return;
        }
        SecretChatStore.Session created = store.createOrGet(sender, target, idGenerator.nextId());
        if (created == null) {
            sendError(session, clientId, "BAD_REQUEST", "创建会话失败，请重试", null);
            return;
        }
        pushSessionStarted(sender, target, created.id(), true);
        notifyPeerStarted(target, sender, created.id(), false);
    }

    /** 群成员判定：互为任一共同群成员即可发起（对齐「群聊成员可互相发起」）。 */
    private boolean shareAnyGroup(String userA, String userB) {
        try {
            return groupMemberRepository.countSharedGroups(userA, userB) > 0;
        } catch (Exception e) {
            log.warn("查询共同群失败: {} / {}, error={}", userA, userB, e.getMessage());
            return false;
        }
    }

    /** 发送密聊消息：会话必须仍存在，且发送方是成员；接收方不在线则只回执给发送方。 */
    private void handleMessage(WebSocketSession session, String sender, Map<String, Object> payload) {
        Object clientId = payload.get("clientId");
        String sid = payload.get("sessionId") == null ? null : payload.get("sessionId").toString();
        String content = payload.get("content") == null ? null : payload.get("content").toString();
        if (sid == null || content == null || content.isBlank()) {
            sendError(session, clientId, "BAD_REQUEST", "参数不完整", null);
            return;
        }
        SecretChatStore.Session conv = store.get(sid);
        if (conv == null || !conv.belongsTo(sender)) {
            sendError(session, clientId, "BAD_REQUEST", "会话不存在或已结束", null);
            return;
        }
        String peer = conv.peerOf(sender);
        long msgId = idGenerator.nextId();
        long now = System.currentTimeMillis();

        Map<String, Object> stored = new LinkedHashMap<>();
        stored.put("id", String.valueOf(msgId));
        stored.put("sessionId", sid);
        stored.put("sender", sender);
        stored.put("content", content);
        stored.put("time", now);
        store.saveMessage(sid, String.valueOf(msgId), stored);

        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("type", "secret_message");
        frame.put("id", String.valueOf(msgId));
        frame.put("sessionId", sid);
        frame.put("sender", sender);
        frame.put("senderNickname", nicknameService.of(sender));
        frame.put("content", content);
        frame.put("time", now);
        frame.put("ttl", SecretChatStore.MESSAGE_TTL.toSeconds());

        // 接收方在线才推；不在线时消息保留 30 秒 TTL 自然过期，不做补发
        String peerNode = userNodeRegistry.lookup(SecretChatDeliveryPublisher.NAMESPACE, peer);
        if (peerNode == null || peerNode.isBlank()) {
            sendError(session, clientId, "PEER_SECRET_OFFLINE", "对方密聊不在线，消息未送达", null);
        } else if (nodeIdentity.getNodeId().equals(peerNode)) {
            deliverToLocal(peer, frame);
        } else {
            deliveryPublisher.publish(peer, frame);
        }
        // 发送方自己的其它连接（多标签/弹窗监听）也同步一份
        deliverToLocal(sender, frame);
    }

    /** 主动断开会话：删除会话与全部消息 key，并通知对端。 */
    private void handleEnd(WebSocketSession session, String sender, Map<String, Object> payload) {
        String sid = payload.get("sessionId") == null ? null : payload.get("sessionId").toString();
        if (sid == null) {
            return;
        }
        SecretChatStore.Session conv = store.get(sid);
        if (conv == null || !conv.belongsTo(sender)) {
            return;
        }
        SecretChatStore.Session removed = store.delete(sid);
        if (removed == null) {
            return;
        }
        String reason = "对方已结束密聊";
        pushSessionEnded(sender, sid, reason, sender);
        notifyPeerEnded(removed.peerOf(sender), sid, reason, sender);
    }

    /** 账号级下线：某用户最后一条密聊连接关闭，删除其全部会话并通知所有对端。 */
    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String username = (String) session.getAttributes().get("username");
        SessionRegistry.get().unregister(CHANNEL, session);
        if (username == null) {
            return;
        }
        Set<WebSocketSession> sessions = activeSessions.get(username);
        if (sessions != null) {
            sessions.remove(session);
            if (sessions.isEmpty()) {
                activeSessions.remove(username, sessions);
            }
        }
        // 还有其它密聊连接（多标签/弹窗监听）时不清理，避免误杀
        if (activeSessions.containsKey(username)) {
            return;
        }
        userNodeRegistry.unregister(SecretChatDeliveryPublisher.NAMESPACE, username);
        cleanupUserSessions(username);
    }

    private void cleanupUserSessions(String username) {
        java.util.List<SecretChatStore.Session> sessions = store.listByUser(username);
        for (SecretChatStore.Session conv : sessions) {
            SecretChatStore.Session removed = store.delete(conv.id());
            if (removed == null) {
                continue;
            }
            String peer = removed.peerOf(username);
            Map<String, Object> frame = new LinkedHashMap<>();
            frame.put("type", "session_ended");
            frame.put("sessionId", conv.id());
            frame.put("reason", "对方已下线，密聊已结束");
            frame.put("by", username);
            String peerNode = userNodeRegistry.lookup(SecretChatDeliveryPublisher.NAMESPACE, peer);
            if (peerNode == null || peerNode.isBlank()) {
                continue;
            }
            if (nodeIdentity.getNodeId().equals(peerNode)) {
                deliverToLocal(peer, frame);
            } else {
                deliveryPublisher.publish(peer, frame);
            }
        }
    }

    /**
     * 定期续期密聊路由。
     *
     * <p>路由 TTL 为 16 分钟，而密聊连接是随登录常驻的长连接；不续期的话，
     * 连接存活超过 TTL 后对方 {@code lookup} 会查不到节点，误判「对方未开启密聊」。
     * 每 5 分钟按活跃连接续期一次。</p>
     */
    @Scheduled(fixedDelay = 300_000, initialDelay = 60_000)
    public void refreshRoutes() {
        for (String username : activeSessions.keySet()) {
            String node = userNodeRegistry.lookup(SecretChatDeliveryPublisher.NAMESPACE, username);
            if (nodeIdentity.getNodeId().equals(node)) {
                userNodeRegistry.refresh(SecretChatDeliveryPublisher.NAMESPACE, username);
            } else {
                // 路由被别的节点覆盖（如换端登录），以当前实际连接为准重新登记
                userNodeRegistry.register(SecretChatDeliveryPublisher.NAMESPACE, username);
            }
        }
    }

    // ---------------- 本地投递 ----------------

    private void deliverToLocal(String username, Map<String, Object> frame) {
        Set<WebSocketSession> sessions = activeSessions.get(username);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        for (WebSocketSession s : new ArrayList<>(sessions)) {
            if (!s.isOpen()) {
                sessions.remove(s);
                continue;
            }
            sendJson(s, frame);
        }
    }

    /** 供跨节点订阅器回调：把远端投来的帧交给本节点用户。 */
    public void deliverFromNode(String targetUser, Map<String, Object> payload) {
        deliverToLocal(targetUser, payload);
    }

    /** 系统默认头像文件名：等同于「没有上传过头像」，返回 null 让前端用首字头像。 */
    private static final String DEFAULT_AVATAR = "default_avatar.png";

    /** 对方头像文件名（前端自行拼静态资源地址）；查不到返回 null，由前端回落首字头像。 */
    private String avatarOf(String username) {
        try {
            String avatar = userRepository.findByUsername(username)
                    .map(com.im.pivot.entity.User::getAvatar)
                    .orElse(null);
            if (avatar == null || avatar.isBlank() || DEFAULT_AVATAR.equals(avatar)) {
                return null;
            }
            return avatar;
        } catch (Exception e) {
            log.debug("查询密聊头像失败: username={}, error={}", username, e.getMessage());
            return null;
        }
    }

    private void pushSessionStarted(String to, String peer, String sid, boolean includeSelf) {
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("type", "session_started");
        frame.put("sessionId", sid);
        frame.put("peer", peer);
        frame.put("peerNickname", nicknameService.of(peer));
        frame.put("peerAvatar", avatarOf(peer));
        frame.put("time", System.currentTimeMillis());
        deliverToLocal(to, frame);
    }

    private void notifyPeerStarted(String peer, String from, String sid, boolean unused) {
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("type", "session_started");
        frame.put("sessionId", sid);
        frame.put("peer", from);
        frame.put("peerNickname", nicknameService.of(from));
        frame.put("peerAvatar", avatarOf(from));
        frame.put("time", System.currentTimeMillis());
        String peerNode = userNodeRegistry.lookup(SecretChatDeliveryPublisher.NAMESPACE, peer);
        if (peerNode == null || peerNode.isBlank()) {
            return;
        }
        if (nodeIdentity.getNodeId().equals(peerNode)) {
            deliverToLocal(peer, frame);
        } else {
            deliveryPublisher.publish(peer, frame);
        }
    }

    private void pushSessionEnded(String to, String sid, String reason, String by) {
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("type", "session_ended");
        frame.put("sessionId", sid);
        frame.put("reason", reason);
        frame.put("by", by);
        deliverToLocal(to, frame);
    }

    private void notifyPeerEnded(String peer, String sid, String reason, String by) {
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("type", "session_ended");
        frame.put("sessionId", sid);
        frame.put("reason", reason);
        frame.put("by", by);
        String peerNode = userNodeRegistry.lookup(SecretChatDeliveryPublisher.NAMESPACE, peer);
        if (peerNode == null || peerNode.isBlank()) {
            return;
        }
        if (nodeIdentity.getNodeId().equals(peerNode)) {
            deliverToLocal(peer, frame);
        } else {
            deliveryPublisher.publish(peer, frame);
        }
    }

    private void sendJson(WebSocketSession session, Object message) {
        if (session == null || !session.isOpen()) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(message);
            synchronized (session) {
                session.sendMessage(new TextMessage(json));
            }
        } catch (Exception e) {
            log.debug("密聊帧发送失败: {}", e.getMessage());
        }
    }

    private void sendError(WebSocketSession session, Object clientId, String code,
                           String errorMessage, Integer retryAfterMs) {
        Map<String, Object> error = new HashMap<>();
        error.put("type", "error");
        error.put("code", code);
        error.put("message", errorMessage);
        if (clientId != null) {
            error.put("clientId", clientId);
        }
        if (retryAfterMs != null) {
            error.put("retryAfterMs", retryAfterMs);
        }
        sendJson(session, error);
    }
}
