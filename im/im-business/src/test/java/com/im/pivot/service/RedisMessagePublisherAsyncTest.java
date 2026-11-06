package com.im.pivot.service;

import com.im.pivot.config.NodeIdentity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * RedisMessagePublisher 的单用户异步投递：不阻塞调用线程、队列满丢最旧且不抛错。
 */
class RedisMessagePublisherAsyncTest {

    @SuppressWarnings("unchecked")
    private final RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
    private final NodeIdentity nodeIdentity = mock(NodeIdentity.class);
    private final AtomicInteger published = new AtomicInteger();
    private final CountDownLatch workerStarted = new CountDownLatch(1);
    private final CountDownLatch workerRelease = new CountDownLatch(1);

    private RedisMessagePublisher publisher;

    @BeforeEach
    void setUp() {
        when(nodeIdentity.getNodeId()).thenReturn("node-test");
        doAnswer(invocation -> {
            int count = published.incrementAndGet();
            if (count == 1) {
                // 第一条任务卡住发布线程，制造队列积压
                workerStarted.countDown();
                workerRelease.await(5, TimeUnit.SECONDS);
            }
            return null;
        }).when(redisTemplate).convertAndSend(anyString(), any(Object.class));

        publisher = new RedisMessagePublisher(redisTemplate, nodeIdentity);
    }

    @AfterEach
    void tearDown() {
        workerRelease.countDown();
        publisher.shutdown();
    }

    @Test
    void 异步投递不在调用线程里等待Redis() throws Exception {
        long start = System.nanoTime();
        publisher.publishToUserAsync("anonymous", "u1", "MATCHED");
        publisher.publishToUserAsync("anonymous", "u2", "MATCHED");
        publisher.publishToUserAsync("anonymous", "u3", "MATCHED");
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000L;

        assertTrue(elapsedMillis < 200,
                "调用方不应被 Redis 阻塞，实际耗时 " + elapsedMillis + "ms");
        assertTrue(workerStarted.await(2, TimeUnit.SECONDS), "异步任务应已在工作线程执行");
    }

    @Test
    void 队列满时丢弃最旧任务且不抛错() throws Exception {
        // 队列容量 1024 + 1 条执行中
        int capacity = 1024;
        int submitted = capacity + 80;

        publisher.publishToUserAsync("anonymous", "u0", "m0");
        assertTrue(workerStarted.await(2, TimeUnit.SECONDS), "首条任务应占用工作线程");

        for (int i = 1; i < submitted; i++) {
            publisher.publishToUserAsync("anonymous", "u" + i, "m" + i);
        }

        workerRelease.countDown();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (published.get() < capacity + 1 && System.nanoTime() < deadline) {
            Thread.sleep(5L);
        }

        assertEquals(capacity + 1, published.get(),
                "队列满应丢弃最旧任务：只保留 1 条执行中 + " + capacity + " 条排队");
    }

    @Test
    void 发布器关闭后异步投递不抛错() {
        workerRelease.countDown();
        publisher.shutdown();
        publisher.publishToUserAsync("anonymous", "u1", "MATCHED");
    }
}
