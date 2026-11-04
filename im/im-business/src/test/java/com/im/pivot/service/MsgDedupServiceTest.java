package com.im.pivot.service;

import com.im.pivot.service.impl.MsgDedupServiceImpl;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 消息幂等标记测试：MGET 精确剔除重投、EVAL 批量写标记、Redis 故障全量放行。
 */
class MsgDedupServiceTest {

    @SuppressWarnings("unchecked")
    private ValueOperations<String, String> valueOps(StringRedisTemplate redis) {
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        return ops;
    }

    @Test
    void filterProcessedReturnsOnlyAlreadyMarkedIds() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = valueOps(redis);
        // 第一条已处理（重投），第二条是新消息
        when(ops.multiGet(List.of("im:pmsg:done:c-1", "im:pmsg:done:c-2")))
                .thenReturn(Arrays.asList("1", null));

        MsgDedupService service = new MsgDedupServiceImpl(redis);
        Set<String> processed = service.filterProcessed(List.of("c-1", "c-2"));

        assertEquals(Set.of("c-1"), processed);
    }

    @Test
    void filterProcessedFailsOpenOnRedisError() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = valueOps(redis);
        when(ops.multiGet(anyList())).thenThrow(new IllegalStateException("redis down"));

        MsgDedupService service = new MsgDedupServiceImpl(redis);

        // Redis 故障全量放行：宁可极小概率重复，不能丢消息
        assertTrue(service.filterProcessed(List.of("c-1", "c-2")).isEmpty());
    }

    @Test
    void filterProcessedHandlesNullResult() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = valueOps(redis);
        when(ops.multiGet(anyList())).thenReturn(null);

        MsgDedupService service = new MsgDedupServiceImpl(redis);

        assertTrue(service.filterProcessed(List.of("c-1")).isEmpty());
    }

    @Test
    void filterProcessedHandlesEmptyInput() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        MsgDedupService service = new MsgDedupServiceImpl(redis);

        assertTrue(service.filterProcessed(List.of()).isEmpty());
        assertTrue(service.filterProcessed(null).isEmpty());
    }

    @Test
    void markProcessedWritesBatchWithTtl() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), anyString())).thenReturn(2L);

        MsgDedupService service = new MsgDedupServiceImpl(redis);
        service.markProcessed(List.of("c-1", "c-2"));

        verify(redis).execute(any(RedisScript.class),
                eq(List.of("im:pmsg:done:c-1", "im:pmsg:done:c-2")),
                eq(String.valueOf(48 * 3600)));
    }

    @Test
    void markProcessedSwallowsRedisErrors() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), anyString()))
                .thenThrow(new IllegalStateException("redis down"));

        MsgDedupService service = new MsgDedupServiceImpl(redis);
        // 不抛出即通过：标记失败不能打断落库主流程
        service.markProcessed(List.of("c-1"));
    }

    @Test
    void markProcessedSkipsEmptyInput() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        MsgDedupService service = new MsgDedupServiceImpl(redis);

        service.markProcessed(List.of());

        verify(redis, never()).execute(any(RedisScript.class), anyList(), anyString());
    }
}

