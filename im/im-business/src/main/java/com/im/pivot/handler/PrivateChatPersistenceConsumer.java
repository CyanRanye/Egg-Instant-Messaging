package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.config.RocketMQConfig;
import com.im.pivot.model.PrivateChatMqMessage;
import com.im.pivot.service.PendingRecallService;
import com.im.pivot.service.PrivateChatDeliveryPublisher;
import com.im.pivot.service.PrivateChatPersistenceService;
import com.im.pivot.service.UnreadCountService;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.common.message.MessageExt;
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

    private static final int BATCH_SIZE = 100;

    private final PrivateChatPersistenceService persistenceService;
    private final PrivateChatDeliveryPublisher deliveryPublisher;
    private final UnreadCountService unreadCountService;
    private final PendingRecallService pendingRecallService;
    private final ObjectMapper objectMapper;
    private final NodeIdentity nodeIdentity;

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

            if (i < updated.length && updated[i] > 0) {
                // 新插入才增加未读；按会话聚合，减少 Redis 调用
                increments.merge(
                        new ConversationKey(message.getReceiverId(), message.getSenderId()),
                        1L,
                        Long::sum);
            }
        }

        // 每个会话一次 INCRBY；同一接收方的多个会话，最后一次返回最终总未读
        Map<Long, Long> totalsByReceiverId = new HashMap<>();
        for (Map.Entry<ConversationKey, Long> entry : increments.entrySet()) {
            ConversationKey key = entry.getKey();
            long total = unreadCountService.increment(
                    key.receiverId(), key.senderId(), entry.getValue());
            totalsByReceiverId.put(key.receiverId(), total);
        }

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
        payload.put("isRead", false);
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
