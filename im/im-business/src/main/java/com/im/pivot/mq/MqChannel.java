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

    /** 群扇出：消费线程 -> GROUP_FANOUT，一条群消息扩散给全群，放大倍数高。 */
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
