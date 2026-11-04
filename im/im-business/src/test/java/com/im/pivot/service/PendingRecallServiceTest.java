package com.im.pivot.service;

import com.im.pivot.service.impl.PendingRecallServiceImpl;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PendingRecallServiceTest {

    private static final String KEY = "im:private:recall:pending";

    @SuppressWarnings("unchecked")
    private SetOperations<String, String> setOps(StringRedisTemplate redis) {
        SetOperations<String, String> ops = mock(SetOperations.class);
        when(redis.opsForSet()).thenReturn(ops);
        return ops;
    }

    @Test
    void markAddsMessageToPendingSet() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        SetOperations<String, String> ops = setOps(redis);

        new PendingRecallServiceImpl(redis).mark(123L);

        verify(ops).add(KEY, "123");
        verify(redis).expire(KEY, Duration.ofSeconds(60));
    }

    @Test
    void consumeReturnsTrueWhenRemoved() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        SetOperations<String, String> ops = setOps(redis);
        when(ops.remove(KEY, "123")).thenReturn(1L);

        assertTrue(new PendingRecallServiceImpl(redis).consumeIfPending(123L));
    }

    @Test
    void consumeReturnsFalseWhenNotPending() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        SetOperations<String, String> ops = setOps(redis);
        when(ops.remove(KEY, "123")).thenReturn(0L);

        assertFalse(new PendingRecallServiceImpl(redis).consumeIfPending(123L));
    }
}

