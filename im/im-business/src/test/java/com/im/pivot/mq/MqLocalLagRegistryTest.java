package com.im.pivot.mq;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 消费端自报积压的登记处测试。
 *
 * <p>群扇出是 BROADCASTING 消费组，broker 看不到它的位点推进，积压只能由消费者自报；
 * 这里保证「没登记 / 取值失败」都退化成本文约定的 -1（未知 → 放行），
 * 而不是误判成积压把通道锁死。</p>
 */
class MqLocalLagRegistryTest {

    private static final String GROUP = MqChannel.GROUP_FANOUT.consumerGroup();

    private final MqLocalLagRegistry registry = new MqLocalLagRegistry();

    @Test
    void 未登记时返回未知() {
        assertEquals(-1L, registry.lagOf(GROUP));
        assertFalse(registry.hasSource(GROUP));
    }

    @Test
    void 登记后按消费者自报值返回() {
        AtomicLong lag = new AtomicLong(1_234);
        registry.register(GROUP, lag::get);
        assertTrue(registry.hasSource(GROUP));
        assertEquals(1_234L, registry.lagOf(GROUP));

        lag.set(0);
        assertEquals(0L, registry.lagOf(GROUP), "归零是可读的真实值，不能当成未知");
    }

    @Test
    void 注销后回到未知() {
        registry.register(GROUP, () -> 888L);
        assertEquals(888L, registry.lagOf(GROUP));

        registry.unregister(GROUP);
        assertEquals(-1L, registry.lagOf(GROUP));
        assertFalse(registry.hasSource(GROUP));
    }

    @Test
    void 取值异常时按未知处理() {
        registry.register(GROUP, () -> {
            throw new IllegalStateException("offset store 未就绪");
        });
        assertEquals(-1L, registry.lagOf(GROUP), "取值失败必须放行，不能把异常当成积压");
    }

    @Test
    void 重复登记以最后一次为准() {
        registry.register(GROUP, () -> 1L);
        registry.register(GROUP, () -> 2L);
        assertEquals(2L, registry.lagOf(GROUP));
    }
}
