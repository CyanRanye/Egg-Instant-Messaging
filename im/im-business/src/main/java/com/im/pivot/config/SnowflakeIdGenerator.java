package com.im.pivot.config;

import org.springframework.stereotype.Component;

/**
 * Snowflake ID 生成器（私聊消息主键）。
 *
 * 41 bit 毫秒时间戳 + 10 bit 节点 + 12 bit 序列，单节点每毫秒最多 4096 个 ID。
 * 节点位取 NodeIdentity 的哈希，保证多业务节点生成的消息 ID 不冲突。
 */
@Component
public class SnowflakeIdGenerator {

    private static final long EPOCH_MILLIS = 1704067200000L; // 2024-01-01T00:00:00Z
    private static final long NODE_BITS = 10;
    private static final long SEQUENCE_BITS = 12;
    private static final long MAX_SEQUENCE = (1L << SEQUENCE_BITS) - 1;

    private final long nodeId;
    private long lastTimestamp = -1L;
    private long sequence = 0L;

    public SnowflakeIdGenerator(NodeIdentity nodeIdentity) {
        this.nodeId = Math.floorMod(nodeIdentity.getNodeId().hashCode(), 1 << NODE_BITS);
    }

    public synchronized long nextId() {
        long timestamp = System.currentTimeMillis();
        if (timestamp < lastTimestamp) {
            long offset = lastTimestamp - timestamp;
            try {
                Thread.sleep(Math.min(offset, 5L));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            timestamp = System.currentTimeMillis();
            if (timestamp < lastTimestamp) {
                timestamp = lastTimestamp;
            }
        }

        if (timestamp == lastTimestamp) {
            sequence = (sequence + 1) & MAX_SEQUENCE;
            if (sequence == 0) {
                while ((timestamp = System.currentTimeMillis()) <= lastTimestamp) {
                    Thread.onSpinWait();
                }
            }
        } else {
            sequence = 0L;
        }

        lastTimestamp = timestamp;
        return ((timestamp - EPOCH_MILLIS) << (NODE_BITS + SEQUENCE_BITS))
                | (nodeId << SEQUENCE_BITS)
                | sequence;
    }
}
