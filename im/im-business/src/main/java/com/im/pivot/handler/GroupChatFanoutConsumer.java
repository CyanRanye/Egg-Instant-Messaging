package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.config.RocketMQConfig;
import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.mq.MqLocalLagRegistry;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.client.consumer.store.OffsetStore;
import org.apache.rocketmq.client.consumer.store.ReadOffsetType;
import org.apache.rocketmq.client.impl.factory.MQClientInstance;
import org.apache.rocketmq.common.message.MessageQueue;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.remoting.protocol.heartbeat.MessageModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 群聊消息扩散消费者。
 *
 * <p>用于接收并处理群聊消息，包括普通消息、系统消息。</p>
 *
 * <p><b>为什么不用 {@code @RocketMQMessageListener}：</b>它按<b>单条</b>分发，
 * 1,200 msg/s 的上行意味着每秒 1,200 次回调、1,200 次 JSON 解析、
 * 每条消息各遍历一次全部分片。自建 {@link DefaultMQPushConsumer} 后
 * 一次拉取最多 {@value #BATCH_SIZE} 条，按 {@code group:{id}} 分组后
 * 每组按 {@value #MAX_BATCH_PER_CHANNEL} 条一窗调用 {@link WorldFanoutEngine#broadcastBatch}
 * （单组超过窗口大小时会多次调用）——连接集合的遍历次数从“消息条数”降到“批内群数 × 窗口数”。</p>
 *
 * <p>仍然保持 {@link MessageModel#BROADCASTING}：每个节点都要拿到全量扩散消息，
 * 才能推给连在自己身上的群成员。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GroupChatFanoutConsumer {

    /** 单次拉取/消费的最大条数。与 broker 的 maxTransferCount 保持一致才不会被压回 32。 */
    private static final int BATCH_SIZE = 64;

    private final WorldFanoutEngine fanoutEngine;
    private final ObjectMapper objectMapper;
    private final NodeIdentity nodeIdentity;
    private final MqLocalLagRegistry localLagRegistry;

    @Value("${rocketmq.name-server:}")
    private String nameServer;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile DefaultMQPushConsumer consumer;
    private ScheduledExecutorService starter;
    /** 积压刷新调度，与启动重试分开，避免查询 broker 位点时拖慢启动重试 */
    private ScheduledExecutorService lagRefresher;
    /** 积压刷新周期（秒），与 lag 采集周期保持一致 */
    private static final long LAG_REFRESH_SECONDS = 10;
    /** 本节点相对队列最大位点的未消费条数；-1 表示尚未算出来（未知） */
    private final AtomicLong localLag = new AtomicLong(-1);

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        starter = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "group-fanout-starter");
            t.setDaemon(true);
            return t;
        });
        // 立即尝试启动；RocketMQ 未就绪时每 10 秒重试
        starter.scheduleWithFixedDelay(this::tryStart, 0, 10, TimeUnit.SECONDS);

        // 本节点积压单独一条调度：要查 broker 的最大位点，不能和启动重试抢同一条线程
        lagRefresher = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "group-fanout-lag");
            t.setDaemon(true);
            return t;
        });
        lagRefresher.scheduleWithFixedDelay(this::refreshLocalLag, 10, LAG_REFRESH_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * 刷新本节点积压：Σ(队列最大位点 − 本地位点)。
     *
     * <p>BROADCASTING 的位点写在消费端本地文件，broker 的消费统计看不到它推进了多少，
     * 所以这条通道的 lag 只能由消费者自己算，再通过 {@link MqLocalLagRegistry} 交给准入闸门。</p>
     *
     * <p>位点为 -1 的队列（尚未提交过进度）不参与求和：{@code maxOffset - (-1)} 会把整个
     * 队列的历史量都算成积压，正是之前把通道锁死在 HARD 的那个错误口径。</p>
     */
    void refreshLocalLag() {
        DefaultMQPushConsumer current = consumer;
        if (current == null) {
            localLag.set(-1);
            return;
        }
        try {
            var impl = current.getDefaultMQPushConsumerImpl();
            OffsetStore store = impl.getOffsetStore();
            MQClientInstance factory = impl.getmQClientFactory();
            if (store == null || factory == null) {
                localLag.set(-1);
                return;
            }
            Set<MessageQueue> queues = impl.getRebalanceImpl().getProcessQueueTable().keySet();
            if (queues.isEmpty()) {
                localLag.set(-1);
                return;
            }
            long total = 0;
            boolean any = false;
            for (MessageQueue queue : new ArrayList<>(queues)) {
                long local = store.readOffset(queue, ReadOffsetType.READ_FROM_MEMORY);
                if (local < 0) {
                    continue;
                }
                long max = factory.getMQAdminImpl().maxOffset(queue);
                total += Math.max(0, max - local);
                any = true;
            }
            localLag.set(any ? total : -1);
        } catch (Exception e) {
            // 取不到就按未知处理，闸门会放行，不能因为监控失败把聊天链路卡住
            localLag.set(-1);
            log.debug("刷新群扇出积压失败: {}", e.getMessage());
        }
    }

    private synchronized void tryStart() {
        if (!running.get() || consumer != null) {
            return;
        }
        DefaultMQPushConsumer next = null;
        try {
            next = new DefaultMQPushConsumer(RocketMQConfig.GROUP_FANOUT_CONSUMER_GROUP);
            next.setNamesrvAddr(nameServer);
            // 广播模式下每个节点独立维护本地位点，instanceName 必须区分节点
            next.setInstanceName(RocketMQConfig.GROUP_FANOUT_CONSUMER_GROUP + "-" + nodeIdentity.getNodeId());
            next.setMessageModel(MessageModel.BROADCASTING);
            next.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_LAST_OFFSET);
            // 两个都要设：pullBatchSize 决定单次拉取条数（默认 32）
            next.setPullBatchSize(BATCH_SIZE);
            next.setConsumeMessageBatchMaxSize(BATCH_SIZE);
            next.setConsumeThreadMin(8);
            next.setConsumeThreadMax(32);
            next.subscribe(RocketMQConfig.GROUP_FANOUT_TOPIC, "MSG || SYSTEM");
            next.registerMessageListener((MessageListenerConcurrently) (messages, context) -> {
                try {
                    handleBatch(messages);
                    return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
                } catch (Exception e) {
                    // 扩散失败只影响实时推送，消息已落库，重投可接受
                    log.error("群聊扩散处理失败，触发 MQ 重试: size={}", messages.size(), e);
                    return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                }
            });
            next.start();
            consumer = next;
            localLagRegistry.register(RocketMQConfig.GROUP_FANOUT_CONSUMER_GROUP, localLag::get);
            log.info("群聊扩散消费者已启动: group={}, node={}, mode=BROADCASTING, batchSize={}",
                    RocketMQConfig.GROUP_FANOUT_CONSUMER_GROUP, nodeIdentity.getNodeId(), BATCH_SIZE);
        } catch (Exception e) {
            log.error("群聊扩散消费者启动失败，10s 后重试: {}", e.getMessage());
            if (next != null) {
                try {
                    next.shutdown();
                } catch (Exception ignored) {
                    // 启动失败后的清理失败无需处理
                }
            }
        }
    }

    // ==================== 消息处理 ====================

    /** 单条处理入口（单元测试与单条投递） */
    public void onMessage(MessageExt message) {
        handleBatch(List.of(message));
    }

    /**
     * 单次 {@code broadcastBatch} 投递的最大条数。
     *
     * <p>单连接发送队列默认容量 64，一次投太多会立刻触发“丢最旧”甚至进入关闭流程。
     * 取 32 是为了留一半缓冲：即使某个客户端正在追积压，这一批也不会把它挤出队头。</p>
     */
    private static final int MAX_BATCH_PER_CHANNEL = 32;

    /**
     * 批量处理：解析 → 按频道分组 → 每组按 {@value #MAX_BATCH_PER_CHANNEL} 条一窗扇出。
     *
     * <p>分组是这一步的核心收益：同一批次里 64 条消息若只涉及 20 个群，
     * 每个群的连接集合只遍历一次，而不是 64 次。</p>
     *
     * <p><b>注意</b>：每组并不是「只调用一次 {@code broadcastBatch}」——单组超过
     * {@value #MAX_BATCH_PER_CHANNEL} 条时会切窗多次调用（例如 40 条 = 32 + 8），
     * 窗口大小固定为 {@value #MAX_BATCH_PER_CHANNEL}，给单连接队列留一半缓冲。</p>
     */
    void handleBatch(List<MessageExt> messages) {
        if (messages == null || messages.isEmpty()) {
            return;
        }
        Map<String, List<String>> byChannel = new LinkedHashMap<>();
        for (MessageExt raw : messages) {
            for (FanoutItem item : parse(raw)) {
                byChannel
                        .computeIfAbsent("group:" + item.groupId(), key -> new ArrayList<>())
                        .add(item.payload());
            }
        }
        for (Map.Entry<String, List<String>> entry : byChannel.entrySet()) {
            List<String> payloads = entry.getValue();
            for (int i = 0; i < payloads.size(); i += MAX_BATCH_PER_CHANNEL) {
                List<String> window = payloads.subList(
                        i, Math.min(i + MAX_BATCH_PER_CHANNEL, payloads.size()));
                fanoutEngine.broadcastBatch(entry.getKey(), window);
            }
        }
    }

    /** 一条待扩散的消息：目标群 + 已序列化的推送帧 */
    private record FanoutItem(Long groupId, String payload) {
    }

    /**
     * 解析一条 MQ 消息，返回其中包含的扩散条目。
     *
     * <p>同时支持单条与批量两种格式：</p>
     * <pre>
     * 单条：{"targetGroup":42,"payload":"{...}"}
     * 批量：{"batch":true,"items":[{"targetGroup":42,"payload":"{...}"}, ...]}
     * </pre>
     *
     * @return 空列表表示毒丸消息，直接丢弃不重试
     */
    private List<FanoutItem> parse(MessageExt raw) {
        String body = new String(raw.getBody(), StandardCharsets.UTF_8);
        Map<String, Object> msgMap;
        try {
            msgMap = objectMapper.readValue(body, Map.class);
        } catch (Exception e) {
            // 消息体损坏：重试也必然失败，直接确认消费，避免毒丸消息导致反复重试
            log.error("解析群聊扩散RocketMQ消息失败, 丢弃该消息: {}", body, e);
            return List.of();
        }

        Object itemsObj = msgMap.get("items");
        if (itemsObj instanceof List<?> items) {
            List<FanoutItem> result = new ArrayList<>(items.size());
            for (Object element : items) {
                if (!(element instanceof Map<?, ?> item)) {
                    continue;
                }
                Long groupId = toLong(item.get("targetGroup"));
                Object payload = item.get("payload");
                if (groupId == null || payload == null) {
                    continue;
                }
                result.add(new FanoutItem(groupId, String.valueOf(payload)));
            }
            if (result.isEmpty()) {
                log.warn("群聊扩散批量消息不含有效条目, 丢弃该消息: {}", body);
            }
            return result;
        }

        Long targetGroup = toLong(msgMap.get("targetGroup"));
        Object payload = msgMap.get("payload");
        if (targetGroup == null || payload == null) {
            log.warn("群聊扩散RocketMQ消息缺少必要字段, 丢弃该消息: {}", body);
            return List.of();
        }
        return List.of(new FanoutItem(targetGroup, String.valueOf(payload)));
    }

    /** Jackson 反序列化 JSON number 可能得到 Integer，统一转 Long */
    private Long toLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).longValue();
        try { return Long.valueOf(value.toString()); } catch (NumberFormatException e) { return null; }
    }

    @PreDestroy
    public synchronized void stop() {
        running.set(false);
        localLagRegistry.unregister(RocketMQConfig.GROUP_FANOUT_CONSUMER_GROUP);
        if (lagRefresher != null) {
            lagRefresher.shutdownNow();
            lagRefresher = null;
        }
        if (starter != null) {
            starter.shutdownNow();
            starter = null;
        }
        if (consumer != null) {
            try {
                consumer.shutdown();
            } catch (Exception e) {
                log.warn("关闭群聊扩散消费者失败: {}", e.getMessage());
            }
            consumer = null;
        }
    }
}
