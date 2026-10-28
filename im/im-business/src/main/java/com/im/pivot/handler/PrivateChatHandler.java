package com.im.pivot.handler;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.RocketMQConfig;
import com.im.pivot.config.SnowflakeIdGenerator;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.entity.PrivateMessage;
import com.im.pivot.model.PrivateChatMqMessage;
import com.im.pivot.model.WsErrorCode;
import com.im.pivot.mq.MqBusyException;
import com.im.pivot.mq.MqChannel;
import com.im.pivot.mq.MqSendGate;
import com.im.pivot.repository.PrivateMessageRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.ContactRelationCache;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.PendingRecallService;
import com.im.pivot.service.PrivateChatDeliveryPublisher;
import com.im.pivot.service.PrivateMessageService;
import com.im.pivot.service.SensitiveWordService;
import com.im.pivot.service.UnreadCountService;
import com.im.pivot.service.UserNodeRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendCallback;
import org.apache.rocketmq.client.producer.SendResult;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 私聊 WebSocket 信令处理器
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PrivateChatHandler extends TextWebSocketHandler implements WsChannelMonitor {
    private final Map<String, Set<WebSocketSession>> activeSessions = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final PrivateMessageRepository messageRepository;
    private final UserRepository userRepository;
    private final PrivateMessageService privateMessageService;
    private final ContactRelationCache contactRelationCache;
    private final UnreadCountService unreadCountService;
    private final SnowflakeIdGenerator idGenerator;
    private final UserNodeRegistry userNodeRegistry;
    private final PrivateChatPersistenceConsumer persistenceConsumer;
    private final PrivateChatDeliveryPublisher deliveryPublisher;
    private final PendingRecallService pendingRecallService;
    private final MqSendGate mqSendGate;
    private final IpRegionService ipRegionService;
    private final SensitiveWordService sensitiveWordService;

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    /** 反压拒绝后建议客户端等待的毫秒数，作为 error 帧里的 retryAfterMs 下发 */
    private static final int BUSY_RETRY_AFTER_MS = 500;
    /** 消费端未就绪时建议等待更久，避免客户端立刻形成重试风暴 */
    private static final int UNAVAILABLE_RETRY_AFTER_MS = 2000;

    /**
     * 上线补发未读消息的独立线程池：有界队列 + 丢弃策略，
     * 避免建连风暴时在握手线程里同步查库、逐条推送。
     */
    private static final ExecutorService OFFLINE_PUSH_EXECUTOR = new ThreadPoolExecutor(
            4, 16, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2000),
            r -> {
                Thread t = new Thread(r, "ws-private-offline-push");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.DiscardPolicy());

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        SessionRegistry.get().register(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username == null) {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason("未认证"));
            return;
        }

        // 同一用户允许存在多条私聊连接（页面 + 消息弹窗、多个标签页），投递时全部推送。
        // 之前用单个 session 覆盖，后建的连接会把先建的挤掉，表现为聊天页不再收消息、
        // 但弹窗仍在弹。
        Set<WebSocketSession> sessions = activeSessions.computeIfAbsent(
                username, k -> ConcurrentHashMap.newKeySet());
        boolean firstConnection = sessions.isEmpty();
        sessions.add(session);
        userNodeRegistry.register(username);

        // 未读计数走 Redis；离线消息补发移出握手线程，最多补发 200 条
        userRepository.findByUsername(username).ifPresent(user -> {
            session.getAttributes().put("userId", user.getId());

            long unreadCount = unreadCountService.rebuildTotal(user.getId());
            try {
                sendUnreadCount(session, unreadCount);
            } catch (IOException e) {
                log.warn("发送未读计数失败, username={}: {}", username, e.getMessage());
            }

            // 离线消息只补发给第一条连接，避免页面和弹窗各收一遍
            if (firstConnection) {
                OFFLINE_PUSH_EXECUTOR.execute(() -> {
                    try {
                        pushOfflineMessages(session, user.getId());
                    } catch (Exception e) {
                        log.warn("推送离线消息失败, username={}: {}", username, e.getMessage());
                    }
                });
            }
        });
    }

    /**
     * 上线后拉取离线消息：把接收方尚未读的消息逐条以 message 格式推给客户端，
     * 让会话列表摘要、未读数和会话缓存在上线后立即被填充。
     */
    private void pushOfflineMessages(WebSocketSession session, Long receiverId) throws IOException {
        // 最多补发 200 条，剩余由客户端走历史接口拉取，避免一次加载全部未读
        List<PrivateMessage> unread = messageRepository
                .findTop200ByReceiverIdAndIsReadFalseOrderBySentTimeAsc(receiverId);
        if (unread.isEmpty()) return;

        // 批量解析用户 id -> username
        Set<Long> userIds = new HashSet<>();
        for (PrivateMessage m : unread) {
            userIds.add(m.getSenderId());
            userIds.add(m.getReceiverId());
        }
        Map<Long, String> usernameCache = new HashMap<>();
        userRepository.findAllById(userIds)
                .forEach(u -> usernameCache.put(u.getId(), u.getUsername()));

        // 同一发送者的属地只查一次 Redis
        Map<Long, String> regionCache = new HashMap<>();
        for (PrivateMessage m : unread) {
            Map<String, Object> msg = new HashMap<>();
            msg.put("type", "message");
            msg.put("id", String.valueOf(m.getId()));
            msg.put("senderId", m.getSenderId());
            msg.put("receiverId", m.getReceiverId());
            msg.put("sender", usernameCache.getOrDefault(m.getSenderId(), "未知用户"));
            msg.put("receiver", usernameCache.getOrDefault(m.getReceiverId(), "未知用户"));
            msg.put("content", m.getContent());
            msg.put("tp", m.getTp() != null ? m.getTp() : "");
            msg.put("time", m.getSentTime().toString());
            msg.put("isRead", m.isRead());
            msg.put("ipRegion", regionCache.computeIfAbsent(m.getSenderId(),
                    id -> ipRegionService.getByUsername(usernameCache.get(id))));
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(msg)));
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String sender = (String) session.getAttributes().get("username");
        if (sender == null) {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason("未认证"));
            return;
        }
        Map<String, Object> payload = objectMapper.readValue(
                message.getPayload(),
                new TypeReference<Map<String, Object>>() {}
        );

        try {
            if ("message".equals(payload.get("type"))) {
                handleMessage(session, sender, payload);
            } else if ("read_receipt".equals(payload.get("type"))) {
                handleReadReceipt(session, payload);
            } else if ("typing".equals(payload.get("type"))) {
                handleTyping(sender, payload);
            } else if ("recall".equals(payload.get("type"))) {
                handleRecall(session, sender, payload);
            }
        } catch (Exception e) {
            session.close(CloseStatus.SERVER_ERROR.withReason("处理消息时出错: " + e.getMessage()));
        }
    }

    private void handleMessage(WebSocketSession session, String sender, Map<String, Object> payload) throws Exception {
        String receiver = (String) payload.get("receiver");
        String content = (String) payload.get("content");
        // 敏感词过滤（打码后再落库/转发）
        if (content != null) {
            content = sensitiveWordService.filter(content);
        }
        String tp = (String) payload.get("tp");
        // 发送者ID以会话为准，避免客户端伪造 senderId
        Long senderId = (Long) session.getAttributes().get("userId");
        if (senderId == null) {
            senderId = toLong(payload.get("senderId"));
        }
        Long receiverId = toLong(payload.get("receiverId"));
        Object clientIdObj = payload.get("tempId") != null ? payload.get("tempId") : payload.get("id");
        String clientId = clientIdObj == null ? null : String.valueOf(clientIdObj);

        if (receiver == null || senderId == null || receiverId == null) {
            sendError(session, clientIdObj, WsErrorCode.BAD_REQUEST, "缺少必要参数", null);
            return;
        }

        // 验证是否是好友关系
        if (!isValidContact(sender, receiver)) {
            sendError(session, clientIdObj, WsErrorCode.BAD_REQUEST,
                    "无法发送消息：不是好友关系或用户不存在", null);
            return;
        }

        // 消费端未就绪：消息进 MQ 也没人落库，直接拒绝
        if (!persistenceConsumer.isReady()) {
            sendError(session, clientIdObj, WsErrorCode.SERVICE_UNAVAILABLE,
                    "消息服务暂不可用，请稍后重试", UNAVAILABLE_RETRY_AFTER_MS);
            return;
        }

        String ipRegion = ipRegionService.getByIp((String) session.getAttributes().get("ip"));
        String sentTime = LocalDateTime.now().format(TIME_FORMATTER);
        long messageId = idGenerator.nextId();

        PrivateChatMqMessage mqMessage = new PrivateChatMqMessage(
                messageId,
                clientId,
                senderId,
                receiverId,
                sender,
                receiver,
                content != null ? content : "",
                tp,
                sentTime,
                System.currentTimeMillis(),
                ipRegion
        );

        // 序列化放在抢许可之前：序列化失败不该白占一个在途名额
        String mqBody;
        try {
            mqBody = objectMapper.writeValueAsString(mqMessage);
        } catch (Exception e) {
            log.error("私聊消息序列化失败: id={}, error={}", messageId, e.getMessage());
            sendError(session, clientIdObj, WsErrorCode.SEND_FAILED, "消息发送失败，请重试", BUSY_RETRY_AFTER_MS);
            return;
        }

        try {
            mqSendGate.sendAsync(MqChannel.PRIVATE_PERSIST, RocketMQConfig.PRIVATE_CHAT_PERSIST_TOPIC, mqBody,
                    new SendCallback() {
                        @Override
                        public void onSuccess(SendResult sendResult) {
                            Map<String, Object> ack = new HashMap<>();
                            ack.put("type", "message_ack");
                            ack.put("id", String.valueOf(messageId));
                            ack.put("clientId", clientIdObj);
                            ack.put("time", sentTime);
                            ack.put("ipRegion", ipRegion);
                            sendJson(session, ack);
                        }

                        @Override
                        public void onException(Throwable e) {
                            log.error("私聊消息发送到持久化MQ失败: id={}, error={}", messageId, e.getMessage());
                            sendError(session, clientIdObj, WsErrorCode.SEND_FAILED,
                                    "消息发送失败，请重试", BUSY_RETRY_AFTER_MS);
                        }
                    });
        } catch (MqBusyException e) {
            // 有界闸门拒绝：消息没有进入 MQ，立刻回"服务繁忙"让客户端自己重试，
            // 而不是像以前那样无限排队直到把堆撑到 3.9GB
            log.warn("私聊消息被反压拒绝: id={}, channel={}, inFlight={}/{}",
                    messageId, e.getChannel().key(), e.getInFlight(), e.getPermits());
            sendError(session, clientIdObj, WsErrorCode.SERVER_BUSY,
                    "服务繁忙，请稍后重试", BUSY_RETRY_AFTER_MS);
        } catch (Exception e) {
            log.error("私聊消息发送到持久化MQ失败: id={}, error={}", messageId, e.getMessage());
            sendError(session, clientIdObj, WsErrorCode.SEND_FAILED,
                    "消息发送失败，请重试", BUSY_RETRY_AFTER_MS);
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
            log.debug("私聊消息发送失败: {}", e.getMessage());
        }
    }

    /**
     * 错误帧。code 供前端区分可重试与不可重试；retryAfterMs 为 None 表示不建议重试。
     *
     * @param code          {@link WsErrorCode}
     * @param retryAfterMs  建议等待毫秒数，null 表示不需要重试
     */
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

    // 消息撤回方法
    private void handleRecall(WebSocketSession session, String sender, Map<String, Object> payload) throws Exception {
        Object messageIdObj = payload.get("messageId");
        String receiver = (String) payload.get("receiver");
        Long senderId = (Long) session.getAttributes().get("userId");
        if (senderId == null) {
            senderId = toLong(payload.get("senderId"));
        }

        if (messageIdObj == null || receiver == null || senderId == null) return;

        Long messageId;
        try {
            if (messageIdObj instanceof String) messageId = Long.parseLong((String) messageIdObj);
            else if (messageIdObj instanceof Integer) messageId = ((Integer) messageIdObj).longValue();
            else if (messageIdObj instanceof Long) messageId = (Long) messageIdObj;
            else throw new IllegalArgumentException("无效的消息ID类型");
        } catch (Exception e) {
            throw new IllegalArgumentException("无效的消息ID格式", e);
        }

        if (!isValidContact(sender, receiver)) return;

        int deleted = privateMessageService.deleteMessageByIdAndSenderId(messageId, senderId);
        if (deleted == 0) {
            // 消息可能还在异步落库队列里，先标记，持久化消费者插入后会删除并跳过投递。
            // 客户端临时 ID（13 位 Date.now）不是 Snowflake（19 位），标记了也匹配不到。
            if (messageId >= 1_000_000_000_000_000L) {
                pendingRecallService.mark(messageId);
            } else {
                log.warn("撤回使用了客户端临时ID，消息可能尚未收到ACK: messageId={}, sender={}",
                        messageId, sender);
            }
        }

        Map<String, Object> recallMessage = new HashMap<>();
        recallMessage.put("type", "recall");
        // Snowflake ID 超过 JS 安全整数范围，必须字符串化，否则前端解析后尾数丢失，
        // 与消息里的 id 对不上，撤回事件会被静默忽略
        recallMessage.put("messageId", String.valueOf(messageId));
        recallMessage.put("sender", sender);
        String recallJson = objectMapper.writeValueAsString(recallMessage);

        try {
            deliveryPublisher.publish(receiver, recallJson, null);
        } catch (Exception e) {
            log.warn("撤回通知投递失败: receiver={}, messageId={}, error={}",
                    receiver, messageId, e.getMessage());
        }
    }

    private void handleReadReceipt(WebSocketSession session, Map<String, Object> payload) {
        Object messageIdObj = payload.get("messageId");
        if (messageIdObj == null) return;

        Long messageId;
        if (messageIdObj instanceof Integer) messageId = ((Integer) messageIdObj).longValue();
        else if (messageIdObj instanceof Long) messageId = (Long) messageIdObj;
        else if (messageIdObj instanceof String) {
            try { messageId = Long.parseLong((String) messageIdObj); } catch (NumberFormatException e) { return; }
        } else return;

        Long receiverId = (Long) session.getAttributes().get("userId");
        if (receiverId == null) return;

        Long senderId = toLong(payload.get("senderId"));
        if (senderId != null) {
            // 客户端带了 senderId：单条 UPDATE，不再先查后改
            int updated = messageRepository.markAsReadByIdAndReceiver(messageId, receiverId);
            if (updated > 0) {
                unreadCountService.decrement(receiverId, senderId, updated);
            }
            return;
        }

        // 兼容未带 senderId 的旧客户端：查一次消息拿到发送者，再更新
        messageRepository.findById(messageId).ifPresent(msg -> {
            if (!receiverId.equals(msg.getReceiverId()) || msg.isRead()) return;
            msg.setRead(true);
            messageRepository.save(msg);
            unreadCountService.decrement(receiverId, msg.getSenderId(), 1);
        });
    }

    private void handleTyping(String sender, Map<String, Object> payload) throws IOException {
        String receiver = (String) payload.get("contact");
        String type = "typing".equals(payload.get("type")) ? "typing" : "typing_end";

        Map<String, Object> typingMessage = new HashMap<>();
        typingMessage.put("type", type);
        typingMessage.put("sender", sender);
        String typingJson = objectMapper.writeValueAsString(typingMessage);

        try {
            deliveryPublisher.publish(receiver, typingJson, null);
        } catch (Exception e) {
            log.debug("正在输入通知投递失败: receiver={}, error={}", receiver, e.getMessage());
        }
    }

    private boolean isValidContact(String user1, String user2) {
        return contactRelationCache.isContact(user1, user2);
    }

    private void sendUnreadCount(WebSocketSession session, long count) throws IOException {
        Map<String, Object> unreadMessage = new HashMap<>();
        unreadMessage.put("type", "unread_count");
        unreadMessage.put("count", count);
        synchronized (session) {
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(unreadMessage)));
        }
    }

    public WebSocketSession getSession(String username) {
        Set<WebSocketSession> sessions = activeSessions.get(username);
        if (sessions == null) {
            return null;
        }
        for (WebSocketSession session : sessions) {
            if (session.isOpen()) {
                return session;
            }
        }
        return null;
    }

    @Override
    public String channel() {
        return "/wss/private-chat";
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        SessionRegistry.get().unregister(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username != null) {
            Set<WebSocketSession> sessions = activeSessions.get(username);
            if (sessions != null) {
                sessions.remove(session);
                // 只有该用户最后一条连接关闭时才摘除节点路由
                if (sessions.isEmpty()) {
                    activeSessions.remove(username, sessions);
                    userNodeRegistry.unregister(username);
                }
            }
        }
    }

    /**
     * 本节点投递入口：由 PrivateChatNodeSubscriber 从 Redis 节点频道收到事件后调用。
     */
    public void deliverToLocal(String username, String payloadJson, Long unreadCount) {
        Set<WebSocketSession> sessions = activeSessions.get(username);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        for (WebSocketSession session : new ArrayList<>(sessions)) {
            if (!session.isOpen()) {
                sessions.remove(session);
                continue;
            }
            try {
                synchronized (session) {
                    session.sendMessage(new TextMessage(payloadJson));
                    if (unreadCount != null && unreadCount >= 0) {
                        sendUnreadCount(session, unreadCount);
                    }
                }
            } catch (Exception e) {
                log.warn("本节点私聊投递失败, username={}: {}", username, e.getMessage());
                sessions.remove(session);
            }
        }
    }

    /**
     * 同一接收方一批消息：一次锁内写完，再发一次未读数。
     */
    public void deliverBatchToLocal(String username, List<String> payloads, Long unreadCount) {
        if (payloads == null || payloads.isEmpty()) {
            return;
        }
        Set<WebSocketSession> sessions = activeSessions.get(username);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        for (WebSocketSession session : new ArrayList<>(sessions)) {
            if (!session.isOpen()) {
                sessions.remove(session);
                continue;
            }
            try {
                synchronized (session) {
                    for (String payload : payloads) {
                        session.sendMessage(new TextMessage(payload));
                    }
                    if (unreadCount != null && unreadCount >= 0) {
                        sendUnreadCount(session, unreadCount);
                    }
                }
            } catch (Exception e) {
                log.warn("本节点私聊批量投递失败, username={}: {}", username, e.getMessage());
                sessions.remove(session);
            }
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) throws Exception {
        session.close(CloseStatus.SERVER_ERROR.withReason("传输错误: " + exception.getMessage()));
    }

    private Long toLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).longValue();
        try { return Long.valueOf(value.toString()); } catch (NumberFormatException e) { return null; }
    }
}
