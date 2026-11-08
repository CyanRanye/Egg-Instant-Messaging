package com.im.pivot.handler;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.im.pivot.config.RocketMQConfig;
import com.im.pivot.config.SnowflakeIdGenerator;
import com.im.pivot.fanout.FrameBatchCodec;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.entity.PrivateMessage;
import com.im.pivot.entity.User;
import com.im.pivot.model.PrivateChatMqMessage;
import com.im.pivot.model.WsErrorCode;
import com.im.pivot.mq.MqBusyException;
import com.im.pivot.mq.MqChannel;
import com.im.pivot.mq.MqSendGate;
import com.im.pivot.repository.PrivateMessageRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.ContactRelationCache;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.PendingRecallService;
import com.im.pivot.service.PrivateChatDeliveryPublisher;
import com.im.pivot.service.PrivateMessageService;
import com.im.pivot.service.SensitiveWordService;
import com.im.pivot.service.UnreadCountService;
import com.im.pivot.service.PrivateAckMetrics;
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
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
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
    private final NicknameService nicknameService;
    private final PrivateAckMetrics ackMetrics;

    /**
     * username → userId 本地缓存：建连时解析发送者身份不再每次查库。
     * 10 分钟 TTL + 10 万上限，用户量超过后按 LRU 淘汰，不需要按用户显式失效。
     */
    private final Cache<String, Long> userIdCache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(10))
            .maximumSize(100_000)
            .build();

    /**
     * 建连未读总数初始化执行器：4 线程 + 1000 有界队列。
     * 连接风暴时把 SUM 从 WS 建连线程挪到后台；队列满直接丢弃并记日志，
     * 客户端后续收消息时仍会拿到未读数，不影响主链路。
     */
    private final ThreadPoolExecutor unreadInitExecutor = new ThreadPoolExecutor(
            4, 4, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1000),
            runnable -> {
                Thread thread = new Thread(runnable, "private-unread-init");
                thread.setDaemon(true);
                return thread;
            },
            (runnable, executor) -> log.warn("私聊建连未读初始化任务被丢弃: queue={}, active={}",
                    executor.getQueue().size(), executor.getActiveCount()));

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    /** 语音消息时长上限（对齐微信的 60 秒） */
    private static final int VOICE_MAX_SECONDS = 60;
    /** 语音在对象存储中的 key 前缀（对外 /uploads/chat-mp3/…） */
    private static final String VOICE_PATH_PREFIX = "chat-mp3/";
    /** 视频在对象存储中的 key 前缀（对外 /uploads/chat-mp4/…） */
    private static final String VIDEO_PATH_PREFIX = "chat-mp4/";

    /** 反压拒绝后建议客户端等待的毫秒数，作为 error 帧里的 retryAfterMs 下发 */
    private static final int BUSY_RETRY_AFTER_MS = 500;
    /** 消费端未就绪时建议等待更久，避免客户端立刻形成重试风暴 */
    private static final int UNAVAILABLE_RETRY_AFTER_MS = 2000;

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        SessionRegistry.get().register(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username == null) {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason("未认证"));
            return;
        }

        // 同一用户允许存在多条私聊连接（页面 + 消息弹窗、多个标签页），投递时全部推送。
        // 若只保留单个 session，后建的连接会挤掉先建的，表现为聊天页收不到消息、
        // 但弹窗仍在弹。
        Set<WebSocketSession> sessions = activeSessions.computeIfAbsent(
                username, k -> ConcurrentHashMap.newKeySet());
        sessions.add(session);
        userNodeRegistry.register(username);

        // 未读计数以 conversation_unread 小表为唯一事实源：建连时 SUM 一次推给客户端
        // （不再走 Redis 计数缓存，避免缓存与事实源脱节出现脏红点）。
        // 历史消息不在此处补发：会话内容由客户端拉历史接口加载，
        // 会话摘要由 conversation-summaries 批量接口填充；
        // 若补发「最近 200 条」，客户端会把历史当新消息逐条上屏/响铃/累加未读，
        // 表现为「每次打开私聊页红点都亮一下再被清掉」「切个页面弹窗炸一波」。
        // userId 走本地缓存，SUM 挪到有界执行器异步执行，建连主路径不再同步查库。
        Long userId = resolveUserId(username);
        if (userId != null) {
            session.getAttributes().put("userId", userId);
            scheduleUnreadInit(session, username, userId);
        }
    }

    /** 解析发送者 userId：缓存优先，未命中才查库并回填。 */
    private Long resolveUserId(String username) {
        Long cached = username == null ? null : userIdCache.getIfPresent(username);
        if (cached != null) {
            return cached;
        }
        Long userId = userRepository.findByUsername(username).map(User::getId).orElse(null);
        if (userId != null) {
            userIdCache.put(username, userId);
        }
        return userId;
    }

    /** 建连未读总数异步推送：不阻塞 WS 线程，任务内再校验连接是否仍存活。 */
    private void scheduleUnreadInit(WebSocketSession session, String username, Long userId) {
        try {
            unreadInitExecutor.execute(() -> {
                try {
                    long unreadCount = unreadCountService.rebuildTotal(userId);
                    if (!session.isOpen()) {
                        return;
                    }
                    sendUnreadCount(session, unreadCount);
                } catch (Exception e) {
                    log.warn("建连未读计数初始化失败, username={}: {}", username, e.getMessage());
                }
            });
        } catch (RejectedExecutionException e) {
            log.warn("建连未读计数任务提交失败, username={}", username);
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
            } else if ("typing".equals(payload.get("type"))) {
                handleTyping(sender, payload);
            } else if ("typing_end".equals(payload.get("type"))) {
                // 显式结束「正在输入」：原路由漏了这条，前端发的 typing_end 永远到不了对端，
                // 对方只能等 3 秒超时，正在输入的提示无法立即消失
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

        Integer msgType = toInt(payload.get("msgType"));
        Integer voiceDuration = toInt(payload.get("voiceDuration"));
        // 兼容未带 msgType 的老客户端：有媒体路径就是图片，否则纯文本
        if (msgType == null) {
            msgType = (tp != null && !tp.isBlank())
                    ? PrivateMessage.TYPE_IMAGE : PrivateMessage.TYPE_TEXT;
        }
        if (msgType == PrivateMessage.TYPE_VOICE) {
            // 语音路径只允许走统一上传通道落下的 chat-mp3/ 前缀，
            // 否则客户端可以塞任意 key 让接收方去 /uploads/** 拉别的东西
            String voicePath = tp == null ? "" : tp.trim();
            if (!voicePath.startsWith(VOICE_PATH_PREFIX) || !voicePath.toLowerCase().endsWith(".mp3")) {
                sendError(session, clientIdObj, WsErrorCode.BAD_REQUEST, "语音文件路径不合法", null);
                return;
            }
            tp = voicePath;
            // 语音消息不携带文本；时长服务端兜底钳制，防止客户端上报 9999 秒
            content = "";
            voiceDuration = voiceDuration == null ? 0 : voiceDuration;
            voiceDuration = Math.max(1, Math.min(VOICE_MAX_SECONDS, voiceDuration));
        } else if (msgType == PrivateMessage.TYPE_VIDEO) {
            // 视频路径同样只允许走统一上传通道落下的 chat-mp4/ 前缀，且必须是 mp4
            String videoPath = tp == null ? "" : tp.trim();
            if (!videoPath.startsWith(VIDEO_PATH_PREFIX) || !videoPath.toLowerCase().endsWith(".mp4")) {
                sendError(session, clientIdObj, WsErrorCode.BAD_REQUEST, "视频文件路径不合法", null);
                return;
            }
            tp = videoPath;
            // 视频消息不携带文本，也没有时长字段
            content = "";
            voiceDuration = null;
        } else if (msgType == PrivateMessage.TYPE_IMAGE) {
            if (tp == null || tp.isBlank()) {
                sendError(session, clientIdObj, WsErrorCode.BAD_REQUEST, "图片路径不能为空", null);
                return;
            }
            voiceDuration = null;
        } else {
            msgType = PrivateMessage.TYPE_TEXT;
            voiceDuration = null;
        }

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
                resolveNickname(session, sender),
                receiver,
                content != null ? content : "",
                tp,
                sentTime,
                System.currentTimeMillis(),
                ipRegion,
                msgType,
                voiceDuration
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
                        /**
                         * broker 确认只说明"消息进了 MQ"，不代表已落库。
                         * 回执统一由 PrivateChatPersistenceConsumer 在批量落库成功后回推，
                         * 所以这里刻意什么都不做——同时也让 RocketMQ 的 4 个回调线程零负担。
                         */
                        @Override
                        public void onSuccess(SendResult sendResult) {
                        }

                        @Override
                        public void onException(Throwable e) {
                            log.error("私聊消息发送到持久化MQ失败: id={}, error={}", messageId, e.getMessage());
                            sendError(session, clientIdObj, WsErrorCode.SEND_FAILED,
                                    "消息发送失败，请重试", BUSY_RETRY_AFTER_MS);
                        }
                    });
        } catch (MqBusyException e) {
            // 有界闸门 / lag 背压拒绝：消息没有进入 MQ，立刻回"服务繁忙"让客户端自己重试，
            // 而不是无限排队直到把堆撑爆
            log.warn("私聊消息被拒: id={}, channel={}, reason={}, inFlight={}/{}",
                    messageId, e.getChannel().key(), e.getReason(), e.getInFlight(), e.getPermits());
            sendError(session, clientIdObj, WsErrorCode.SERVER_BUSY,
                    "服务繁忙，请稍后重试", e.suggestedRetryAfterMs());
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
        } else {
            // 消息行已被删除，接收方该会话的未读计数要同步 -1，
            // 否则撤回后对方徽标会一直挂着那个"1"
            Long finalSenderId = senderId;
            userRepository.findByUsername(receiver).ifPresent(user ->
                    unreadCountService.decrementByRecall(user.getId(), finalSenderId));
        }

        Map<String, Object> recallMessage = new HashMap<>();
        recallMessage.put("type", "recall");
        // Snowflake ID 超过 JS 安全整数范围，必须字符串化，否则前端解析后尾数丢失，
        // 与消息里的 id 对不上，撤回事件会被静默忽略
        recallMessage.put("messageId", String.valueOf(messageId));
        recallMessage.put("sender", sender);
        recallMessage.put("senderNickname", resolveNickname(session, sender));
        String recallJson = objectMapper.writeValueAsString(recallMessage);

        try {
            deliveryPublisher.publish(receiver, recallJson, null);
        } catch (Exception e) {
            log.warn("撤回通知投递失败: receiver={}, messageId={}, error={}",
                    receiver, messageId, e.getMessage());
        }
    }

    private void handleTyping(String sender, Map<String, Object> payload) throws IOException {
        String receiver = (String) payload.get("contact");
        // 路由只在这一条路径上放过 typing / typing_end 两种，直接透传，不再用三元表达式反推
        String type = (String) payload.get("type");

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

    /**
     * 取会话展示昵称：走昵称服务的本地缓存（TTL 60s），
     * 用户改名后无需重连，后续消息会自动带上新昵称。
     */
    private String resolveNickname(WebSocketSession session, String username) {
        return nicknameService.of(username);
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
    public boolean deliverToLocal(String username, String payloadJson, Long unreadCount) {
        Set<WebSocketSession> sessions = activeSessions.get(username);
        if (sessions == null || sessions.isEmpty()) {
            return false;
        }
        boolean delivered = false;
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
                delivered = true;
            } catch (Exception e) {
                log.warn("本节点私聊投递失败, username={}: {}", username, e.getMessage());
                sessions.remove(session);
                ackMetrics.onSessionEvicted();
            }
        }
        return delivered;
    }

    /**
     * 落库回执兜底：路由表查不到发送者所在节点时，先试本节点直接推。
     * 返回是否真正推送过（false = 本节点没有该用户的连接）。
     */
    public boolean pushAckToLocal(String username, String frame) {
        if (username == null || username.isBlank() || frame == null) {
            return false;
        }
        Set<WebSocketSession> sessions = activeSessions.get(username);
        if (sessions == null || sessions.isEmpty()) {
            return false;
        }
        boolean pushed = false;
        for (WebSocketSession session : new ArrayList<>(sessions)) {
            if (!session.isOpen()) {
                sessions.remove(session);
                continue;
            }
            try {
                synchronized (session) {
                    session.sendMessage(new TextMessage(frame));
                }
                pushed = true;
            } catch (Exception e) {
                log.warn("本地推送落库回执失败: user={}, error={}", username, e.getMessage());
            }
        }
        return pushed;
    }

    /**
     * 同一接收方一批消息：一次锁内写完，再发一次未读数。
     */
    public boolean deliverBatchToLocal(String username, List<String> payloads, Long unreadCount) {
        if (payloads == null || payloads.isEmpty()) {
            return false;
        }
        Set<WebSocketSession> sessions = activeSessions.get(username);
        if (sessions == null || sessions.isEmpty()) {
            return false;
        }
        boolean delivered = false;
        for (WebSocketSession session : new ArrayList<>(sessions)) {
            if (!session.isOpen()) {
                sessions.remove(session);
                continue;
            }
            // 同批合并：连接声明 batch=1 且同一批里有多条消息时合成一帧下发。
            // 合并只作用于"这一批已经攒到一起的消息"，不引入任何等待窗口。
            Map<String, Object> attrs = session.getAttributes();
            boolean frameBatch = attrs != null && (Boolean.TRUE.equals(attrs.get("frameBatch"))
                    || "true".equals(String.valueOf(attrs.get("frameBatch"))));
            try {
                synchronized (session) {
                    String merged = frameBatch && payloads.size() > 1
                            ? FrameBatchCodec.build("private", payloads)
                            : null;
                    if (merged != null) {
                        session.sendMessage(new TextMessage(merged));
                    } else {
                        for (String payload : payloads) {
                            session.sendMessage(new TextMessage(payload));
                        }
                    }
                    if (unreadCount != null && unreadCount >= 0) {
                        sendUnreadCount(session, unreadCount);
                    }
                }
                delivered = true;
            } catch (Exception e) {
                log.warn("本节点私聊批量投递失败, username={}: {}", username, e.getMessage());
                sessions.remove(session);
                ackMetrics.onSessionEvicted();
            }
        }
        return delivered;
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

    private Integer toInt(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).intValue();
        String text = value.toString().trim();
        if (text.isEmpty()) return null;
        try { return Integer.valueOf(text); } catch (NumberFormatException e) { return null; }
    }
}
