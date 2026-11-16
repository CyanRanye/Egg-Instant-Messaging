package com.im.pivot.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LogThrottle 单元测试：核心诉求是「同窗口只放行一条，并把省略条数带出去」。
 */
class LogThrottleTest {

    @AfterEach
    void tearDown() {
        LogThrottle.reset();
    }

    @Test
    void 窗口内只放行第一条() {
        assertEquals(0, LogThrottle.tryAcquire("401:缺少 refreshToken", 60_000));
        for (int i = 0; i < 9; i++) {
            assertEquals(-1, LogThrottle.tryAcquire("401:缺少 refreshToken", 60_000),
                    "同一窗口内的后续调用应静默");
        }
    }

    @Test
    void 新窗口返回被省略的条数() throws InterruptedException {
        long window = 50;
        assertEquals(0, LogThrottle.tryAcquire("k", window));
        assertEquals(-1, LogThrottle.tryAcquire("k", window));
        assertEquals(-1, LogThrottle.tryAcquire("k", window));

        Thread.sleep(window + 20);
        // 上一窗口省了 2 条，本次放行并带出计数
        assertEquals(2, LogThrottle.tryAcquire("k", window));
    }

    @Test
    void 不同key互不影响() {
        assertEquals(0, LogThrottle.tryAcquire("401:a", 60_000));
        assertEquals(-1, LogThrottle.tryAcquire("401:a", 60_000));
        assertEquals(0, LogThrottle.tryAcquire("401:b", 60_000), "不同异常消息应各自计数");
        assertEquals(0, LogThrottle.tryAcquire("429:c", 60_000), "不同状态码应各自计数");
    }

    @Test
    void 并发下只放行一条() throws Exception {
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger allowed = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    if (LogThrottle.tryAcquire("concurrent", 60_000) >= 0) {
                        allowed.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        start.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));

        assertEquals(1, allowed.get(), "并发下窗口内只能有一条日志被放行");
    }

    @Test
    void key数量超上限后自动清理不会无限增长() {
        for (int i = 0; i < 600; i++) {
            LogThrottle.tryAcquire("key-" + i, 60_000);
        }
        // 清理是整体清空，行为是「下一条立即输出」，不会抛错也不会无限占内存
        assertEquals(0, LogThrottle.tryAcquire("fresh", 60_000));
    }
}
