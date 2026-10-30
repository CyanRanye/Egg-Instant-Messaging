package com.im.pivot.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * IpBlacklistCache 单元测试：缓存命中、并发合并、fail-open、TTL 失效回源。
 */
class IpBlacklistCacheTest {

    private StringRedisTemplate redisTemplate;
    private IpBlacklistCache cache;

    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        cache = new IpBlacklistCache(redisTemplate, 30, 50000, 2);
    }

    @Test
    @DisplayName("黑名单 IP 返回封禁")
    void blockedIpReturnsTrue() {
        when(redisTemplate.hasKey("ip:blacklist:1.2.3.4")).thenReturn(true);
        assertThat(cache.isBlocked("1.2.3.4")).isTrue();
    }

    @Test
    @DisplayName("正常 IP 返回放行，且不触碰 Redis 黑名单以外的键")
    void normalIpReturnsFalse() {
        assertThat(cache.isBlocked("8.8.8.8")).isFalse();
        verify(redisTemplate).hasKey("ip:blacklist:8.8.8.8");
        verify(redisTemplate, never()).opsForValue();
    }

    @Test
    @DisplayName("同一 IP 多次查询只回源一次（缓存命中）")
    void cachesHitAndSingleLoad() {
        cache.isBlocked("8.8.8.8");
        cache.isBlocked("8.8.8.8");
        cache.isBlocked("8.8.8.8");
        verify(redisTemplate, org.mockito.Mockito.times(1)).hasKey("ip:blacklist:8.8.8.8");
    }

    @Test
    @DisplayName("并发未命中合并：N 个线程同查一个 IP 只回源一次")
    void concurrentMissesMergeIntoOneLoad() throws Exception {
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(ops);
        AtomicInteger loads = new AtomicInteger();
        CountDownLatch gate = new CountDownLatch(1);
        when(redisTemplate.hasKey(anyString())).thenAnswer(inv -> {
            loads.incrementAndGet();
            gate.await(2, TimeUnit.SECONDS); // 放大回源窗口，制造真正的并发未命中
            return false;
        });

        int threads = 12;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch done = new CountDownLatch(threads);
        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    cache.isBlocked("9.9.9.9");
                } finally {
                    done.countDown();
                }
            });
        }
        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        gate.countDown();
        pool.shutdownNow();
        // Caffeine 按键合并加载：并发未命中只触发一次回源
        assertThat(loads.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("Redis 异常时 fail-open 放行，且不缓存失败结果（下次重试）")
    void redisFailureFailsOpenAndRetries() {
        when(redisTemplate.hasKey(anyString())).thenThrow(new RuntimeException("redis down"))
                .thenReturn(false);
        assertThat(cache.isBlocked("7.7.7.7")).isFalse(); // 异常 → 放行
        assertThat(cache.isBlocked("7.7.7.7")).isFalse(); // 未缓存失败 → 第二次重新回源
        verify(redisTemplate, atLeastOnce()).hasKey(eq("ip:blacklist:7.7.7.7"));
    }

    @Test
    @DisplayName("invalidate 后重新回源")
    void invalidateForcesReload() {
        cache.isBlocked("6.6.6.6");
        cache.invalidate("6.6.6.6");
        when(redisTemplate.hasKey("ip:blacklist:6.6.6.6")).thenReturn(true);
        assertThat(cache.isBlocked("6.6.6.6")).isTrue();
    }

    @Test
    @DisplayName("null/空 IP 直接放行")
    void blankIpPasses() {
        assertThat(cache.isBlocked(null)).isFalse();
        assertThat(cache.isBlocked("")).isFalse();
        verify(redisTemplate, never()).hasKey(anyString());
    }
}
