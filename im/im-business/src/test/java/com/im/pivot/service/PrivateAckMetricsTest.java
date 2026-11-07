package com.im.pivot.service;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 落库回执漏斗计数测试。
 */
class PrivateAckMetricsTest {

    private final PrivateAckMetrics metrics = new PrivateAckMetrics();

    @Test
    void 初始全为零() {
        Map<String, Object> snapshot = metrics.snapshot();
        assertEquals(0L, snapshot.get("ackFramesBuilt"));
        assertEquals(0L, snapshot.get("ackLocalMiss"));
        assertEquals(0L, snapshot.get("ackBroadcastDelivered"));
        assertEquals(0L, snapshot.get("sessionEvictedOnError"));
    }

    @Test
    void 计数按事件累加() {
        metrics.onAckBuilt(3);
        metrics.onAckBuilt(2);
        metrics.onAckLocalMiss();
        metrics.onAckBroadcastDelivered();
        metrics.onSessionEvicted();

        Map<String, Object> snapshot = metrics.snapshot();
        assertEquals(5L, snapshot.get("ackFramesBuilt"));
        assertEquals(1L, snapshot.get("ackLocalMiss"));
        assertEquals(1L, snapshot.get("ackBroadcastDelivered"));
        assertEquals(1L, snapshot.get("sessionEvictedOnError"));
    }

    @Test
    void 非正数构建量不计入() {
        metrics.onAckBuilt(0);
        metrics.onAckBuilt(-1);
        assertEquals(0L, metrics.snapshot().get("ackFramesBuilt"));
    }
}
