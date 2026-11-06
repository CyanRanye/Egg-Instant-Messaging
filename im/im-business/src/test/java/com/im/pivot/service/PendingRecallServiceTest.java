package com.im.pivot.service;

import com.im.pivot.service.impl.PendingRecallServiceImpl;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PendingRecallServiceTest {

    private static final String KEY = "im:private:recall:pending";

    @SuppressWarnings("unchecked")
    private SetOperations<String, String> setOps(StringRedisTemplate redis) {
        SetOperations<String, String> ops = mock(SetOperations.class);
        when(redis.opsForSet()).thenReturn(ops);
        return ops;
    }

    /** 脚本返回值即「命中且已移除」的消息 ID 列表 */
    @SuppressWarnings("unchecked")
    private StringRedisTemplate redisReturning(List<Object> hits) {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class))).thenReturn(hits);
        return redis;
    }

    @Test
    void markAddsMessageToPendingSet() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        SetOperations<String, String> ops = setOps(redis);

        new PendingRecallServiceImpl(redis).mark(123L);

        verify(ops).add(KEY, "123");
        verify(redis).expire(KEY, Duration.ofSeconds(60));
    }

    /** 空批次不发 Redis：零待撤回消息时不该有任何往返 */
    @Test
    void emptyBatchSkipsRedisEntirely() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);

        Set<Long> hits = new PendingRecallServiceImpl(redis).filterPending(List.of());

        assertTrue(hits.isEmpty());
        verifyNoInteractions(redis);
    }

    /** 批内只有一条命中 pending：其余正常投递，命中那条返回给调用方删除 */
    @Test
    void batchReturnsOnlyPendingMessageIds() {
        StringRedisTemplate redis = redisReturning(List.of("2"));

        Set<Long> hits = new PendingRecallServiceImpl(redis).filterPending(List.of(1L, 2L, 3L));

        assertEquals(Set.of(2L), hits);
    }

    /** Redis 异常时按「未撤回」放行，避免撤回兜底把正常消息吞掉 */
    @Test
    void batchReturnsEmptyWhenRedisFails() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenThrow(new IllegalStateException("redis down"));

        Set<Long> hits = new PendingRecallServiceImpl(redis).filterPending(List.of(1L, 2L));

        assertTrue(hits.isEmpty());
    }

    /** 幂等场景：整批 500 条只应产生一次 Redis 调用 */
    @Test
    void wholeBatchUsesSingleRedisRoundTrip() {
        StringRedisTemplate redis = redisReturning(List.of());

        new PendingRecallServiceImpl(redis).filterPending(
                java.util.stream.LongStream.rangeClosed(1, 500).boxed().toList());

        verify(redis, org.mockito.Mockito.times(1))
                .execute(any(RedisScript.class), anyList(), any(Object[].class));
    }
}
