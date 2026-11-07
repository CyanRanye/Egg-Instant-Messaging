package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.config.RocketMQConfig;
import com.im.pivot.entity.PrivateMessage;
import com.im.pivot.model.PrivateChatMqMessage;
import com.im.pivot.service.ConversationUnreadService;
import com.im.pivot.service.MsgDedupService;
import com.im.pivot.service.PendingRecallService;
import com.im.pivot.service.PrivateChatDeliveryPublisher;
import com.im.pivot.service.PrivateChatPersistenceService;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.UnreadCountService;
import com.im.pivot.service.UserNodeRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.common.message.MessageExt;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 私聊消息异步持久化消费者。
 *
 * 直接用 DefaultMQPushConsumer：
 * - consumeMessageBatchMaxSize=100，一次消费一批消息；
 * - 批量 INSERT IGNORE，批量提交后才返回 CONSUME_SUCCESS；
 * - 失败返回 RECONSUME_LATER，靠主键 + (sender_id, client_id) 唯一索引保证幂等；
 * - 落库后按接收方节点通过 Redis 投递，替代原 CLUSTERING 私聊消费者。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PrivateChatPersistenceConsumer {

    /** 单批消费/拉取条数：500（1000 时单事务过大、锁持有时间变长，实测无收益） */
    private static final int BATCH_SIZE = 500;

    private final PrivateChatPersistenceService persistenceService;
    private final PrivateChatDeliveryPublisher deliveryPublisher;
    private final UnreadCountService unreadCountService;
    private final PendingRecallService pendingRecallService;
    private final ObjectMapper objectMapper;
    private final NodeIdentity nodeIdentity;
    private final MsgDedupService dedupService;
    private final UserNodeRegistry userNodeRegistry;
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    /**
     * 落库回执兜底需要推送到本节点的发送者连接，但 PrivateChatHandler 已依赖本类
     * （isReady 探测），构造器直接注入会形成循环依赖；用 ObjectProvider 延迟解析。
     */
    private final ObjectProvider<PrivateChatHandler> privateChatHandlerProvider;
    private final com.im.pivot.service.PrivateAckMetrics ackMetrics;

    @Value("${rocketmq.name-server:}")
    private String nameServer;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean ready = new AtomicBoolean(false);

    private volatile DefaultMQPushConsumer consumer;
    private ScheduledExecutorService starter;

    public boolean isReady() {
        return ready.get();
    }

    /** ApplicationReadyEvent 后启动，确保 Redis 投递订阅容器已经就绪 */
    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        starter = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "private-persist-starter");
            t.setDaemon(true);
            return t;
        });
        // 立即尝试启动；RocketMQ 未就绪时每 10 秒重试
        starter.scheduleWithFixedDelay(this::tryStart, 0, 10, TimeUnit.SECONDS);
    }

    private synchronized void tryStart() {
        if (!running.get() || ready.get()) {
            return;
        }
        DefaultMQPushConsumer next = null;
        try {
            next = new DefaultMQPushConsumer(RocketMQConfig.PRIVATE_CHAT_PERSIST_CONSUMER_GROUP);
            next.setNamesrvAddr(nameServer);
            next.setInstanceName(RocketMQConfig.PRIVATE_CHAT_PERSIST_CONSUMER_GROUP + "-" + nodeIdentity.getNodeId());
            next.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_LAST_OFFSET);
            // 两个都要设：pullBatchSize 决定单次拉取条数（默认 32），
            // consumeMessageBatchMaxSize 只是分发上限，不放开 pullBatchSize 的话批量会被卡在 32
            next.setPullBatchSize(BATCH_SIZE);
            next.setConsumeMessageBatchMaxSize(BATCH_SIZE);
            next.setConsumeThreadMin(16);
            next.setConsumeThreadMax(64);
            next.subscribe(RocketMQConfig.PRIVATE_CHAT_PERSIST_TOPIC, "*");
            next.registerMessageListener((MessageListenerConcurrently) (messages, context) -> {
                try {
                    persistBatch(messages);
                    return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
                } catch (Exception e) {
                    log.error("私聊批量落库失败，触发 MQ 重试: size={}", messages.size(), e);
                    return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                }
            });
            next.start();
            consumer = next;
            ready.set(true);
            log.info("私聊异步持久化消费者已启动: group={}, node={}",
                    RocketMQConfig.PRIVATE_CHAT_PERSIST_CONSUMER_GROUP, nodeIdentity.getNodeId());
        } catch (Exception e) {
            ready.set(false);
            log.error("私聊异步持久化消费者启动失败，10s 后重试: {}", e.getMessage());
            if (next != null) {
                try {
                    next.shutdown();
                } catch (Exception ignored) {
                    // 启动失败后的清理失败无需处理
                }
            }
        }
    }

    /**
     * 是否需要做幂等查询：批次中只要有一条是 MQ 重投（reconsumeTimes &gt; 0）就需要。
     * 首次投递的批次直接跳过查询——这是「每批两次 Redis 往返降到一次」的关键，
     * 同时保持「查在落库前、标记在落库后」的安全顺序。
     */
    static boolean shouldCheckDedup(List<MessageExt> messages) {
        if (messages == null || messages.isEmpty()) {
            return false;
        }
        for (MessageExt message : messages) {
            if (message.getReconsumeTimes() > 0) {
                return true;
            }
        }
        return false;
    }

    private void persistBatch(List<MessageExt> messages) throws Exception {
        List<PrivateChatMqMessage> parsed = new ArrayList<>(messages.size());
        for (MessageExt raw : messages) {
            try {
                parsed.add(objectMapper.readValue(
                        new String(raw.getBody(), StandardCharsets.UTF_8), PrivateChatMqMessage.class));
            } catch (Exception e) {
                // 毒丸消息直接丢弃，避免整批无限重试
                log.error("解析私聊持久化消息失败，丢弃: {}", e.getMessage());
            }
        }
        if (parsed.isEmpty()) {
            return;
        }

        // 幂等入口：只有「存在重投消息」的批次才需要查标记。
        // 99.9%+ 的消息是首次投递（reconsumeTimes=0），查标记纯属浪费一次 Redis 往返；
        // MQ 重投（reconsumeTimes>0）时才查，命中说明上一轮已落库、直接剔除。
        // 这比「查+写合并成一条 Lua」更安全：查询仍在落库前、标记仍在落库后，
        // 崩溃窗口只会产生极小概率重复（前端按 id 去重），不会丢消息。
        List<String> clientIds = parsed.stream().map(PrivateChatMqMessage::getClientId).toList();
        if (shouldCheckDedup(messages)) {
            java.util.Set<String> alreadyDone = dedupService.filterProcessed(clientIds);
            if (!alreadyDone.isEmpty()) {
                parsed.removeIf(m -> m.getClientId() != null && alreadyDone.contains(m.getClientId()));
                log.info("剔除重投的已处理消息: size={}", alreadyDone.size());
                if (parsed.isEmpty()) {
                    return;
                }
            }
        }

        persistenceService.persistBatch(parsed);

        // 待撤回判定：整批一次 Redis 往返（原实现是每条消息一次 SREM，
        // 500 条一批就是 500 次串行往返，把 MQ 批量消费的收益全部抵消）。
        java.util.Set<Long> recalledIds = pendingRecallService.filterPending(
                parsed.stream().map(PrivateChatMqMessage::getId).toList());
        for (PrivateChatMqMessage message : parsed) {
            if (recalledIds.contains(message.getId())) {
                deleteWithRecallGuard(message.getId(), recalledIds);
            }
        }

        // 撤回删除成功后才标记已处理。
        // 若先标记再删除，删除失败触发 MQ 重投时会被幂等标记整批过滤，
        // 已撤回的消息将永久残留在历史里；放到删除之后，重投还能再删一次。
        dedupService.markProcessed(clientIds);

        Map<String, List<String>> payloadsByReceiver = new java.util.LinkedHashMap<>();
        Map<String, Long> receiverIds = new HashMap<>();
        Map<ConversationKey, Long> increments = new HashMap<>();
        // 落库回执：同一发送者的一批消息聚合成一条 message_ack_batch，
        // ack 语义是"确实进库了"，同时把逐条 ack 压成批量
        Map<String, List<Map<String, Object>>> acksBySender = new java.util.LinkedHashMap<>();

        for (PrivateChatMqMessage message : parsed) {
            // 撤回删除已在上面的独立循环里完成，这里只跳过投递
            if (recalledIds.contains(message.getId())) {
                continue;
            }

            payloadsByReceiver
                    .computeIfAbsent(message.getReceiver(), key -> new ArrayList<>())
                    .add(buildDeliveryPayload(message));
            receiverIds.put(message.getReceiver(), message.getReceiverId());

            if (message.getSender() != null) {
                acksBySender
                        .computeIfAbsent(message.getSender(), key -> new ArrayList<>())
                        .add(buildAck(message));
            }

            // 未读增量：入口已剔除重投消息，这里逐条累加（按会话聚合，见下方 merge）。
            accumulateUnread(message, increments);
        }

        // 整批一次 UPSERT 写进 conversation_unread（每会话一行），并取回每个接收者的最新总未读。
        // 事实源只有这张小表，没有 Redis 计数缓存，因此这里返回的总量可以直接下发。
        List<ConversationUnreadService.Delta> deltas = new ArrayList<>(increments.size());
        for (Map.Entry<ConversationKey, Long> entry : increments.entrySet()) {
            ConversationKey key = entry.getKey();
            deltas.add(new ConversationUnreadService.Delta(
                    key.receiverId(), key.senderId(), entry.getValue()));
        }
        Map<Long, Long> totalsByReceiverId = unreadCountService.incrementBatch(deltas);

        // 下行投递与落库回执：一次性批量查路由 → 按节点聚合 → 每节点一次 Redis 发布。
        // 逐个目标用户各查一次路由、各发一次 publish 时，每批数百次往返，
        // 全部压在消费线程与 Redis 单连接上，直接抢走上行落库与 ack 的通道。
        // 失败只记日志、不触发 MQ 重投：消息已落库，重投只会被幂等标记剔除，
        // 反而让「下行投递」和「ack」永久丢失（这正是 ack 只送达 40% 的机制）。
        try {
            deliverAndAck(payloadsByReceiver, receiverIds, totalsByReceiverId, acksBySender);
        } catch (Exception e) {
            log.warn("下行投递/落库回执失败(消息已落库,不影响消费进度): {}", e.getMessage());
        }
    }

    /**
     * 批量投递：接收方的消息帧与发送方的 ack 帧合并，按目标节点各发一次。
     */
    private void deliverAndAck(Map<String, List<String>> payloadsByReceiver,
                               Map<String, Long> receiverIds,
                               Map<Long, Long> totalsByReceiverId,
                               Map<String, List<Map<String, Object>>> acksBySender) {
        // 1. 目标用户 = 接收方 + 发送方，一次 MGET 拿全部路由
        java.util.Set<String> targets = new java.util.LinkedHashSet<>(payloadsByReceiver.keySet());
        targets.addAll(acksBySender.keySet());
        java.util.Map<String, String> routes = userNodeRegistry.lookupBatch(
                com.im.pivot.service.UserNodeRegistry.NAMESPACE_PRIVATE, targets);

        // 2. 按目标节点聚合
        java.util.Map<String, java.util.List<PrivateChatDeliveryPublisher.Item>> byNode =
                new java.util.LinkedHashMap<>();

        for (Map.Entry<String, List<String>> entry : payloadsByReceiver.entrySet()) {
            String receiver = entry.getKey();
            String nodeId = routes.get(receiver);
            if (nodeId == null) {
                continue; // 接收方离线：消息已落库，上线后走历史拉取
            }
            Long receiverId = receiverIds.get(receiver);
            Long total = receiverId == null ? null : totalsByReceiverId.get(receiverId);
            byNode.computeIfAbsent(nodeId, k -> new ArrayList<>())
                    .add(new PrivateChatDeliveryPublisher.Item(receiver, entry.getValue(), total));
        }

        // 3. ack 帧：发送者所在节点聚合；路由缺失的走本地直推/广播兜底
        for (Map.Entry<String, List<Map<String, Object>>> entry : acksBySender.entrySet()) {
            String sender = entry.getKey();
            List<Map<String, Object>> acks = entry.getValue();
            if (acks.isEmpty()) {
                continue;
            }
            String frame;
            try {
                frame = objectMapper.writeValueAsString(
                        Map.of("type", "message_ack_batch", "acks", acks));
            } catch (Exception e) {
                log.warn("落库回执序列化失败: sender={}, count={}", sender, acks.size());
                continue;
            }
            String nodeId = routes.get(sender);
            if (nodeId != null) {
                byNode.computeIfAbsent(nodeId, k -> new ArrayList<>())
                        .add(new PrivateChatDeliveryPublisher.Item(sender, java.util.List.of(frame), null, true));
                continue;
            }
            // 路由缺失兜底：先本节点，再广播（广播订阅端会跳过发布者自己，所以本地必须先推）
            PrivateChatHandler handler = privateChatHandlerProvider.getIfAvailable();
            if (handler != null && handler.pushAckToLocal(sender, frame)) {
                continue;
            }
            try {
                redisMessagePublisher.publishToUser("private_ack", sender, frame);
            } catch (Exception e) {
                log.warn("落库回执兜底广播失败: sender={}, error={}", sender, e.getMessage());
            }
        }

        ackMetrics.onAckBuilt(acksBySender.values().stream().mapToInt(java.util.List::size).sum());

        // 4. 每节点一次发布
        for (Map.Entry<String, java.util.List<PrivateChatDeliveryPublisher.Item>> entry : byNode.entrySet()) {
            deliveryPublisher.publishToNodeBatch(entry.getKey(), entry.getValue());
        }
    }

    /**
     * 订阅其他节点广播来的落库回执兜底帧：本节点持有该发送者的连接才推送。
     * 发布节点已先尝试过本地推送，这里只会收到「发送者连接在别的节点」的帧。
     */
    @PostConstruct
    public void registerAckBroadcastHandler() {
        redisMessageSubscriber.registerHandler("private_ack", (msg, raw) -> {
            PrivateChatHandler handler = privateChatHandlerProvider.getIfAvailable();
            if (handler != null && handler.pushAckToLocal(msg.getTargetUser(), msg.getMessagePayload())) {
                ackMetrics.onAckBroadcastDelivered();
            }
        });
    }

    private Map<String, Object> buildAck(PrivateChatMqMessage message) {
        Map<String, Object> ack = new HashMap<>(4);
        // Snowflake ID 超过 JS 安全整数范围，必须字符串化
        ack.put("id", String.valueOf(message.getId()));
        if (message.getClientId() != null) {
            ack.put("clientId", message.getClientId());
        }
        ack.put("time", message.getSentTime());
        if (message.getIpRegion() != null) {
            ack.put("ipRegion", message.getIpRegion());
        }
        return ack;
    }

    /** 会话键：包级可见，便于单测直接断言方向 */
    record ConversationKey(Long receiverId, Long senderId) {
    }

    /**
     * 把一条消息累加进「接收方收件箱」的未读增量。
     *
     * <p>方向很关键：未读属于<b>接收方</b>，key 必须是 {@code (receiverId, senderId)}，
     * 写反会让发送者自己的会话冒红点。</p>
     *
     * <p>抽成独立方法是为了可单测：方向写反或漏累加时，
     * {@link ConversationUnreadService#incrementBatch} 会收到空列表，
     * {@code conversation_unread} 一行都不会写入，且没有任何报错。</p>
     */
    static void accumulateUnread(PrivateChatMqMessage message, Map<ConversationKey, Long> increments) {
        if (message == null || increments == null) {
            return;
        }
        Long receiverId = message.getReceiverId();
        Long senderId = message.getSenderId();
        if (receiverId == null || senderId == null || receiverId.equals(senderId)) {
            return;
        }
        increments.merge(new ConversationKey(receiverId, senderId), 1L, Long::sum);
    }

    private void deleteWithRecallGuard(long messageId, java.util.Set<Long> recalledIds) throws Exception {
        try {
            persistenceService.deleteById(messageId);
        } catch (Exception e) {
            // 整批判定已经把命中 ID 从 pending 集合移除，删除失败要把本批全部重新登记：
            // 否则同一批里尚未删除的撤回消息在重投时会当成正常消息投递出去
            recalledIds.forEach(pendingRecallService::mark);
            throw e;
        }
    }

    private String buildDeliveryPayload(PrivateChatMqMessage message) throws Exception {
        Map<String, Object> payload = new HashMap<>();
        payload.put("type", "message");
        payload.put("id", String.valueOf(message.getId()));
        payload.put("senderId", message.getSenderId());
        payload.put("receiverId", message.getReceiverId());
        payload.put("sender", message.getSender());
        // 展示用昵称；sender 仍是账户号，前端靠它判断消息归属与投递
        payload.put("senderNickname", message.getSenderNickname() != null
                ? message.getSenderNickname() : message.getSender());
        payload.put("receiver", message.getReceiver());
        payload.put("content", message.getContent());
        payload.put("tp", message.getTp() == null ? "" : message.getTp());
        payload.put("msgType", resolveMsgType(message));
        if (message.getVoiceDuration() != null) {
            payload.put("voiceDuration", message.getVoiceDuration());
        }
        payload.put("time", message.getSentTime());
        payload.put("ipRegion", message.getIpRegion());
        return objectMapper.writeValueAsString(payload);
    }

    /** 下行帧的类型：优先用载荷里的，载荷缺少 msgType 时按 tp 推导，与落库口径保持一致 */
    private int resolveMsgType(PrivateChatMqMessage message) {
        Integer msgType = message.getMsgType();
        if (msgType != null) {
            return msgType;
        }
        return (message.getTp() != null && !message.getTp().isBlank())
                ? PrivateMessage.TYPE_IMAGE : PrivateMessage.TYPE_TEXT;
    }

    @PreDestroy
    public synchronized void stop() {
        running.set(false);
        ready.set(false);
        if (starter != null) {
            starter.shutdownNow();
            starter = null;
        }
        if (consumer != null) {
            try {
                consumer.shutdown();
            } catch (Exception e) {
                log.warn("关闭私聊持久化消费者失败: {}", e.getMessage());
            }
            consumer = null;
        }
    }
}
