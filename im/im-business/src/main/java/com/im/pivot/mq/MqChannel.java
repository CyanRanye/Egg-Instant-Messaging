package com.im.pivot.mq;

import com.im.pivot.config.RocketMQConfig;

/**
 * MQ 发送通道。
 *
 * <p>每个通道拥有独立的许可配额、消费组与指标，互不抢占：群扇出打满不会拖垮私聊落库，
 */
public enum MqChannel {

    /**
     * 私聊落库：WS 线程 -> PRIVATE_CHAT_PERSIST。
     * 单条消息占用许可的时长约等于 broker 确认时延，许可数按
     * "目标 tps × p99 时延 × 安全系数" 估算，10k 许可可覆盖约 25k msg/s @400ms。
     */
    PRIVATE_PERSIST("private-persist", "私聊落库", 10_000,
            RocketMQConfig.PRIVATE_CHAT_PERSIST_CONSUMER_GROUP),

    /** 群聊落库：WS 线程 -> GROUP_CHAT，流量远低于私聊，4k 足够。 */
    GROUP_PERSIST("group-persist", "群聊落库", 4_000,
            RocketMQConfig.GROUP_MSG_CONSUMER_GROUP),

    /**
     * 群扇出：消费线程 -> GROUP_FANOUT，一条群消息扩散给全群，放大倍数高。
     *
     * <p>该通道的消费者是 {@code MessageModel.BROADCASTING}：每个节点都要收到全量扩散消息，
     * 位点只保存在消费端本地。broker 上的消费位点不是它推进的，所以积压必须由消费者自己
     * 用「本地位点」上报，见 {@link #brokerLagTrustworthy()}。</p>
     */
    GROUP_FANOUT("group-fanout", "群扇出", 6_000,
            RocketMQConfig.GROUP_FANOUT_CONSUMER_GROUP);

    private final String key;
    private final String label;
    private final int defaultPermits;
    private final String consumerGroup;

    MqChannel(String key, String label, int defaultPermits, String consumerGroup) {
        this.key = key;
        this.label = label;
        this.defaultPermits = defaultPermits;
        this.consumerGroup = consumerGroup;
    }

    /**
     * 该通道的积压能否直接用 broker 侧的消费位点统计得到。
     *
     * <p>{@code CLUSTERING} 消费组的位点由消费者提交到 broker，返回 true。</p>
     *
     * <p>{@code BROADCASTING}（群扇出）返回 false：它的位点写在消费端本地
     * （LocalFileOffsetStore），broker 上要么没有记录、要么只有历史遗留的陈旧值。
     * 用 {@code brokerOffset - consumerOffset} 去算会得到一条「随累计消息量单调增长、
     * 流量停止也不回落」的假积压，一旦越过 hard 阈值就把通道永久锁进 HARD，
     * 上游落库侧持续收到 {@code CONSUME_LAG} 拒绝，链路无法自愈。</p>
     *
     * <p>返回 false 不代表不做 lag 背压，而是改由消费端自报真实积压，
     * 见 {@link MqLocalLagRegistry}。</p>
     */
    public boolean brokerLagTrustworthy() {
        return this != GROUP_FANOUT;
    }

    /** lag 的数据来源，用于监控端点展示 */
    public String lagSource() {
        return brokerLagTrustworthy() ? "broker" : "consumer-local";
    }

    /** 配置键，对应 im.mq.backpressure.{key}.permits */
    public String key() {
        return key;
    }

    public String label() {
        return label;
    }

    public int defaultPermits() {
        return defaultPermits;
    }

    /** 该通道对应的消费组，用于采集消费 lag 做背压 */
    public String consumerGroup() {
        return consumerGroup;
    }
}
