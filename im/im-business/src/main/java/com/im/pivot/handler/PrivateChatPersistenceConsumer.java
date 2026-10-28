package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.config.RocketMQConfig;
import com.im.pivot.model.PrivateChatMqMessage;
import com.im.pivot.service.ConversationUnreadService;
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

    private static final int BATCH_SIZE = 500;

    private final PrivateChatPersistenceService persistenceService;
    private final PrivateChatDeliveryPublisher deliveryPublisher;
    private final UnreadCountService unreadCountService;
    private final PendingRecallService pendingRecallService;
    private final ObjectMapper objectMapper;
    private final NodeIdentity nodeIdentity;
    private final UserNodeRegistry userNodeRegistry;
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    /**
     * 落库回执兜底需要推送到本节点的发送者连接，但 PrivateChatHandler 已依赖本类
     * （isReady 探测），构造器直接注入会形成循环依赖；用 ObjectProvider 延迟解析。
     */
    private final ObjectProvider<PrivateChatHandler> privateChatHandlerProvider;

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

        int[] updated = persistenceService.persistBatch(parsed);

        Map<String, List<String>> payloadsByReceiver = new java.util.LinkedHashMap<>();
        Map<String, Long> receiverIds = new HashMap<>();
        Map<ConversationKey, Long> increments = new HashMap<>();
        // 落库回执：同一发送者的一批消息聚合成一条 message_ack_batch，
        // 把 ack 从"broker 收下"改成"确实进库了"，顺带把逐条 ack 压成批量
        Map<String, List<Map<String, Object>>> acksBySender = new java.util.LinkedHashMap<>();

        for (int i = 0; i < parsed.size(); i++) {
            PrivateChatMqMessage message = parsed.get(i);

            if (pendingRecallService.consumeIfPending(message.getId())) {
                deleteWithRecallGuard(message.getId());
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

            if (i < updated.length && updated[i] > 0) {
                // 新插入才增加未读；按会话聚合，减少 Redis 调用
                increments.merge(
                        new ConversationKey(message.getReceiverId(), message.getSenderId()),
                        1L,
                        Long::sum);
            }
        }

        // 整批一次 UPSERT 写进 conversation_unread（每会话一行），再刷新 Redis 缓存。
        // 同一接收方的多个会话，最后一次 Redis 返回值就是最新总未读。
        List<ConversationUnreadService.Delta> deltas = new ArrayList<>(increments.size());
        for (Map.Entry<ConversationKey, Long> entry : increments.entrySet()) {
            ConversationKey key = entry.getKey();
            deltas.add(new ConversationUnreadService.Delta(
                    key.receiverId(), key.senderId(), entry.getValue()));
        }
        Map<Long, Long> totalsByReceiverId = unreadCountService.incrementBatch(deltas);

        // 每个接收方一次 Redis 发布
        for (Map.Entry<String, List<String>> entry : payloadsByReceiver.entrySet()) {
            String receiver = entry.getKey();
            Long receiverId = receiverIds.get(receiver);
            Long total = receiverId == null ? null : totalsByReceiverId.get(receiverId);
            if (total == null && receiverId != null) {
                total = unreadCountService.getTotal(receiverId);
            }
            deliveryPublisher.publishBatch(receiver, entry.getValue(), total);
        }

        // 落库完成后才回执给发送方；放在消息投递之后，
        // 这样投递失败触发 MQ 重投时不会先发出一批"其实还没送达"的 ack
        publishAcks(acksBySender);
    }

    /**
     * 订阅其他节点广播来的落库回执兜底帧：本节点持有该发送者的连接才推送。
     * 发布节点已先尝试过本地推送，这里只会收到「发送者连接在别的节点」的帧。
     */
    @PostConstruct
    public void registerAckBroadcastHandler() {
        redisMessageSubscriber.registerHandler("private_ack", (msg, raw) -> {
            PrivateChatHandler handler = privateChatHandlerProvider.getIfAvailable();
            if (handler != null) {
                handler.pushAckToLocal(msg.getTargetUser(), msg.getMessagePayload());
            }
        });
    }

    /**
     * 按发送者聚合回执，一次 Redis 发布带一整批 ack。
     *
     * <p>尽力而为：投递失败只记日志，不回退 MQ。否则整批重投会把已投递的消息
     * 再推一遍给接收方，制造重复消息。</p>
     *
     * <p>三级投递：路由表命中 → 定向到发送者所在节点；路由缺失（注册过期/Redis 抖动）
     * → 先本节点直推（发送者大概率就消费在本节点），本地没有连接再广播到其余节点。
     * 此前的实现里路由缺失等同「用户离线」直接静默丢弃——发送者明明在线，
     * ack 却永远到不了，客户端消息会一直停在「发送中」。</p>
     */
    private void publishAcks(Map<String, List<Map<String, Object>>> acksBySender) {
        for (Map.Entry<String, List<Map<String, Object>>> entry : acksBySender.entrySet()) {
            String sender = entry.getKey();
            List<Map<String, Object>> acks = entry.getValue();
            if (acks.isEmpty()) {
                continue;
            }
            String frame;
            try {
                frame = objectMapper.writeValueAsString(Map.of("type", "message_ack_batch", "acks", acks));
            } catch (Exception e) {
                log.warn("落库回执序列化失败: sender={}, count={}", sender, acks.size());
                continue;
            }

            String nodeId = userNodeRegistry.lookup(sender);
            if (nodeId != null && !nodeId.isBlank()) {
                try {
                    deliveryPublisher.publishToNode(nodeId, sender, java.util.List.of(frame), null);
                    continue;
                } catch (Exception e) {
                    log.warn("落库回执定向投递失败, 转兜底: sender={}, error={}", sender, e.getMessage());
                }
            }

            // 路由缺失兜底：先本节点，再广播（广播订阅端会跳过发布者自己，所以本地必须先推）
            PrivateChatHandler handler = privateChatHandlerProvider.getIfAvailable();
            if (handler != null && handler.pushAckToLocal(sender, frame)) {
                continue;
            }
            try {
                redisMessagePublisher.publishToUser("private_ack", sender, frame);
            } catch (Exception e) {
                log.warn("落库回执投递失败(不影响落库): sender={}, count={}, error={}",
                        sender, acks.size(), e.getMessage());
            }
        }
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

    private record ConversationKey(Long receiverId, Long senderId) {
    }

    private void deleteWithRecallGuard(long messageId) throws Exception {
        try {
            persistenceService.deleteById(messageId);
        } catch (Exception e) {
            // 删除失败时重新标记，交给 MQ 重试
            pendingRecallService.mark(messageId);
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
        payload.put("receiver", message.getReceiver());
        payload.put("content", message.getContent());
        payload.put("tp", message.getTp() == null ? "" : message.getTp());
        payload.put("time", message.getSentTime());
        payload.put("ipRegion", message.getIpRegion());
        return objectMapper.writeValueAsString(payload);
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
