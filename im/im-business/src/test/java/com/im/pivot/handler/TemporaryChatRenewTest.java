package com.im.pivot.handler;

import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.SensitiveWordService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 临时聊天室 TTL 续期：N 个房间只产生 1 次 pipeline（无 hasKey），
 * EXPIRE 返回 0 的房间走重建分支。
 */
class TemporaryChatRenewTest {

    private StringRedisTemplate redis;
    private SetOperations<String, String> setOps;
    private HashOperations<String, Object, Object> hashOps;
    private TemporaryChatHandler handler;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        setOps = mock(SetOperations.class);
        hashOps = mock(HashOperations.class);
        when(redis.opsForSet()).thenReturn(setOps);
        when(redis.opsForHash()).thenReturn(hashOps);
        handler = new TemporaryChatHandler(
                mock(RedisMessagePublisher.class),
                mock(RedisMessageSubscriber.class),
                mock(SensitiveWordService.class),
                mock(WorldFanoutEngine.class),
                redis,
                mock(com.im.pivot.service.NicknameService.class),
                mock(com.im.pivot.client.SfuInternalClient.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void 多个房间续期只发一次pipeline且不再hasKey() throws Exception {
        maps(handler).put("s1", "room-1");
        maps(handler).put("s2", "room-2");
        when(redis.executePipelined(any(RedisCallback.class)))
                .thenReturn(List.of(1L, 1L, 1L, 1L));

        handler.renewActiveRooms();

        verify(redis, times(1)).executePipelined(any(RedisCallback.class));
        verify(redis, never()).hasKey(anyString());
        verify(redis, never()).expire(anyString(), anyLong(), any(TimeUnit.class));
        verify(redis, never()).opsForSet();
    }

    @Test
    @SuppressWarnings("unchecked")
    void 元数据过期时按本节点成员重建() throws Exception {
        maps(handler).put("s1", "room-1");
        usernames(handler).put("s1", "alice");
        org.springframework.web.socket.WebSocketSession memberSession =
                mock(org.springframework.web.socket.WebSocketSession.class);
        sessions(handler).put("s1", memberSession);
        // 房间元数据 EXPIRE=0（已过期），成员集合 EXPIRE=1
        when(redis.executePipelined(any(RedisCallback.class)))
                .thenReturn(List.of(0L, 1L));

        handler.renewActiveRooms();

        verify(redis, times(1)).executePipelined(any(RedisCallback.class));
        // 实名化后成员信息写入 memberinfo Hash
        verify(hashOps, times(1)).put(eq("lts:memberinfo:room-1"), eq("alice"), anyString());
        verify(redis, times(1)).expire(eq("lts:memberinfo:room-1"), eq(1800L), eq(TimeUnit.SECONDS));
    }

    @Test
    @SuppressWarnings("unchecked")
    void pipeline失败只记日志不抛异常() throws Exception {
        maps(handler).put("s1", "room-1");
        when(redis.executePipelined(any(RedisCallback.class)))
                .thenThrow(new IllegalStateException("redis down"));

        handler.renewActiveRooms();

        verify(redis, never()).hasKey(anyString());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, org.springframework.web.socket.WebSocketSession> sessions(TemporaryChatHandler handler) throws Exception {
        return (Map<String, org.springframework.web.socket.WebSocketSession>) field(handler, "sessions");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> maps(TemporaryChatHandler handler) throws Exception {
        return (Map<String, String>) field(handler, "sessionToRoomMap");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> usernames(TemporaryChatHandler handler) throws Exception {
        return (Map<String, String>) field(handler, "sessionToUsernameMap");
    }

    private static Object field(TemporaryChatHandler handler, String name) throws Exception {
        Field field = TemporaryChatHandler.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(handler);
    }
}
