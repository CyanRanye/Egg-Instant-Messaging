package com.im.pivot.mq;

import org.apache.rocketmq.common.message.MessageQueue;
import org.apache.rocketmq.remoting.protocol.admin.ConsumeStats;
import org.apache.rocketmq.remoting.protocol.admin.OffsetWrapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 消费 lag 计算口径测试。
 *
 * <p>重点覆盖“位点未提交”的队列：此时 {@code brokerOffset - consumerOffset} 等于该队列的
 * 历史消息总数，直接累加就会得到一条只涨不落的假积压，把通道推进 HARD。</p>
 */
class MqConsumeLagMonitorTest {

    @Test
    void 位点未提交的队列不计入积压() {
        ConsumeStats stats = new ConsumeStats();
        // 队列 0 从未提交位点（consumerOffset = -1）
        stats.getOffsetTable().put(queue(0), wrapper(120_000L, -1L));
        // 队列 1 正常消费，剩 100 条
        stats.getOffsetTable().put(queue(1), wrapper(50_000L, 49_900L));

        assertEquals(100L, MqConsumeLagMonitor.totalDiff(stats),
                "只应统计已提交位点的队列，实际把未提交队列的历史量也算进去了");
    }

    @Test
    void 全部队列都未提交位点时返回未知() {
        ConsumeStats stats = new ConsumeStats();
        stats.getOffsetTable().put(queue(0), wrapper(120_000L, -1L));
        stats.getOffsetTable().put(queue(1), wrapper(80_000L, -1L));

        assertEquals(-1L, MqConsumeLagMonitor.totalDiff(stats),
                "没有任何可用位点时必须返回 -1（未知），由上层按放行处理");
    }

    @Test
    void 位点超过broker位点时按零计() {
        ConsumeStats stats = new ConsumeStats();
        stats.getOffsetTable().put(queue(0), wrapper(1_000L, 1_200L));

        assertEquals(0L, MqConsumeLagMonitor.totalDiff(stats));
    }

    @Test
    void 空统计返回未知() {
        assertEquals(-1L, MqConsumeLagMonitor.totalDiff(null));
        assertEquals(-1L, MqConsumeLagMonitor.totalDiff(new ConsumeStats()));
    }

    private static MessageQueue queue(int id) {
        return new MessageQueue("GROUP_FANOUT", "broker-a", id);
    }

    private static OffsetWrapper wrapper(long brokerOffset, long consumerOffset) {
        OffsetWrapper wrapper = new OffsetWrapper();
        wrapper.setBrokerOffset(brokerOffset);
        wrapper.setConsumerOffset(consumerOffset);
        return wrapper;
    }
}
