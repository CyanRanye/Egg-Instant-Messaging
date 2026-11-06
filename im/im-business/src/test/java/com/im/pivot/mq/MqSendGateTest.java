package com.im.pivot.mq;

import org.apache.rocketmq.client.producer.SendCallback;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

/**
 * MQ 闸门准入测试：快速失败、有界等待被唤醒、超时拒绝、名额不泄漏。
 */
class MqSendGateTest {

    private static final MqChannel CHANNEL = MqChannel.PRIVATE_PERSIST;

    private final RocketMQTemplate template = mock(RocketMQTemplate.class);
    private final MqConsumeLagMonitor lagMonitor = mock(MqConsumeLagMonitor.class);
    private final MqBackpressureProperties properties = new MqBackpressureProperties();
    /** 每次 asyncSend 拿到的回调，测试里用来模拟 broker 确认并归还许可 */
    private final List<SendCallback> callbacks = new CopyOnWriteArrayList<>();

    private MqSendGate gate;

    @BeforeEach
    void setUp() {
        properties.setEnabled(true);
        properties.getLag().setEnabled(false);
        properties.channel(CHANNEL).setPermits(1);

        doAnswer(invocation -> {
            callbacks.add(invocation.getArgument(2));
            return null;
        }).when(template).asyncSend(anyString(), any(Object.class), any(SendCallback.class));

        gate = new MqSendGate(template, properties, lagMonitor);
        gate.init();
    }

    @AfterEach
    void tearDown() {
        gate.destroy();
    }

    @Test
    void 生产侧不等待时许可用满立即拒绝() {
        properties.channel(CHANNEL).setMaxWaitMillis(0);

        gate.sendAsync(CHANNEL, "topic", "payload-1", null);
        assertEquals(1L, gate.inFlight(CHANNEL), "第一条消息应占用唯一许可");

        long start = System.nanoTime();
        MqBusyException rejected = assertThrows(MqBusyException.class,
                () -> gate.sendAsync(CHANNEL, "topic", "payload-2", null));
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000L;

        assertEquals(MqBusyException.Reason.IN_FLIGHT, rejected.getReason());
        assertTrue(elapsedMillis < 100, "max-wait=0 必须立即失败，实际耗时 " + elapsedMillis + "ms");
        assertEquals(1, callbacks.size(), "被拒绝的消息不应进入发送队列");
    }

    @Test
    void 许可归还会唤醒等待中的消费线程() throws Exception {
        properties.channel(CHANNEL).setMaxWaitMillis(1000);
        gate.sendAsync(CHANNEL, "topic", "payload-1", null);

        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread waiter = new Thread(() -> {
            try {
                gate.sendAsync(CHANNEL, "topic", "payload-2", null);
            } catch (Throwable t) {
                failure.set(t);
            }
        }, "mq-gate-waiter");
        waiter.start();

        // 等 waiter 真正进入等待（此时在途仍为 1）
        Thread.sleep(50);
        assertEquals(1L, gate.inFlight(CHANNEL));

        // 模拟 broker 确认归还许可
        callbacks.get(0).onSuccess(mock(SendResult.class));
        waiter.join(2000);

        assertTrue(!waiter.isAlive(), "等待线程应被唤醒而不是等到超时");
        if (failure.get() != null) {
            throw new AssertionError("等待线程不应失败: " + failure.get());
        }
        assertEquals(2, callbacks.size(), "被唤醒后应成功提交第二条");
        assertEquals(1L, gate.inFlight(CHANNEL), "第二条仍在途");
    }

    @Test
    void 超时仍未归还许可则拒绝并不泄漏名额() {
        properties.channel(CHANNEL).setMaxWaitMillis(150);
        gate.sendAsync(CHANNEL, "topic", "payload-1", null);

        long start = System.nanoTime();
        MqBusyException rejected = assertThrows(MqBusyException.class,
                () -> gate.sendAsync(CHANNEL, "topic", "payload-2", null));
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000L;

        assertEquals(MqBusyException.Reason.IN_FLIGHT, rejected.getReason());
        assertTrue(elapsedMillis >= 100, "应至少等待接近 max-wait，实际 " + elapsedMillis + "ms");

        callbacks.get(0).onSuccess(mock(SendResult.class));
        assertEquals(0L, gate.inFlight(CHANNEL), "确认后名额必须归零，不能泄漏");
    }

    @Test
    void 等待中的线程被中断时立即放弃() throws Exception {
        properties.channel(CHANNEL).setMaxWaitMillis(1000);
        gate.sendAsync(CHANNEL, "topic", "payload-1", null);

        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread waiter = new Thread(() -> {
            try {
                gate.sendAsync(CHANNEL, "topic", "payload-2", null);
            } catch (Throwable t) {
                failure.set(t);
            }
        }, "mq-gate-interrupt");
        waiter.start();
        Thread.sleep(50);
        waiter.interrupt();
        waiter.join(2000);

        assertTrue(!waiter.isAlive(), "中断后应立即结束等待");
        assertTrue(failure.get() instanceof MqBusyException,
                "中断后应按拒绝处理，实际: " + failure.get());
    }
}
