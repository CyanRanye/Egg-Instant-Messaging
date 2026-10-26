package com.im.pivot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VoiceCallRegistryTest {

    @SuppressWarnings("unchecked")
    private ValueOperations<String, String> valueOps(StringRedisTemplate redis) {
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        return ops;
    }

    private VoiceCallRegistry registry(StringRedisTemplate redis) {
        return new VoiceCallRegistry(redis, new ObjectMapper());
    }

    @Test
    void tryCreateWritesBothIndexesAndCallObjectAtomically() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any())).thenReturn(1L);

        int result = registry(redis).tryCreate("call-1", "alice", "bob");

        assertEquals(1, result);
        // 被叫索引、主叫索引、通话对象：三者必须在同一个 Lua 脚本里写入，才能防并发抢占
        verify(redis).execute(
                any(RedisScript.class),
                eq(List.of("im:voice:user-call:bob", "im:voice:user-call:alice", "im:voice:call:call-1")),
                eq("call-1"),
                eq("300"),
                any());
    }

    @Test
    void tryCreateReportsBusyWhenCalleeAlreadyInCall() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any())).thenReturn(0L);

        assertEquals(0, registry(redis).tryCreate("call-1", "alice", "bob"));
    }

    @Test
    void tryCreateFailsOpenWhenRedisDown() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any()))
                .thenThrow(new RuntimeException("redis down"));

        // Redis 不可用时不能把所有人都判成忙，否则整站语音直接不可用
        assertEquals(1, registry(redis).tryCreate("call-1", "alice", "bob"));
    }

    @Test
    void currentCallReturnsNullAndCleansIndexWhenCallObjectExpired() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = valueOps(redis);
        when(ops.get("im:voice:user-call:alice")).thenReturn("stale-call");
        when(ops.get("im:voice:call:stale-call")).thenReturn(null);

        assertNull(registry(redis).currentCall("alice"));
        // 索引指向已过期的通话对象时必须顺手清掉，避免用户永久「忙」
        verify(redis).execute(any(RedisScript.class), eq(List.of("im:voice:user-call:alice")), eq("stale-call"));
    }

    @Test
    void currentCallParsesCallObject() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = valueOps(redis);
        when(ops.get("im:voice:user-call:alice")).thenReturn("call-9");
        when(ops.get("im:voice:call:call-9")).thenReturn(
                "{\"callId\":\"call-9\",\"caller\":\"alice\",\"callee\":\"bob\","
                        + "\"state\":\"RINGING\",\"createdAt\":1,\"answeredAt\":0}");

        VoiceCallRegistry.Call call = registry(redis).currentCall("alice");

        assertNotNull(call);
        assertEquals("bob", call.peerOf("alice"));
        assertEquals("alice", call.peerOf("bob"));
        assertTrue(call.isRinging());
        assertFalse(call.isEstablished());
        assertTrue(call.involves("alice"));
        assertFalse(call.involves("carol"));
        assertNull(call.peerOf("carol"));
    }
}
