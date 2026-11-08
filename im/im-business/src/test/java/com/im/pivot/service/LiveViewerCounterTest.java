package com.im.pivot.service;

import com.im.pivot.config.NodeIdentity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 观众数：广播节拍走 totals（pipeline + 1s 缓存），进房/离房只调整缓存，
 * 强制回源 refresh 只留给强一致场景。
 */
class LiveViewerCounterTest {

    private static final String ROOM = "room-1";
    private static final String KEY = "live:viewers:" + ROOM;
    private static final String NODE = "node-1";

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final HashOperations<String, Object, Object> hash = mock(HashOperations.class);
    private final NodeIdentity nodeIdentity = mock(NodeIdentity.class);
    private LiveViewerCounter counter;

    @BeforeEach
    void setUp() {
        when(redis.opsForHash()).thenReturn(hash);
        when(nodeIdentity.getNodeId()).thenReturn(NODE);
        counter = new LiveViewerCounter(redis, nodeIdentity);
    }

    /** 首次 totals 走 pipeline，1s 内第二次直接命中缓存，不再打 Redis */
    @Test
    void totalsUsesPipelineOnceThenCache() {
        when(redis.executePipelined(any(RedisCallback.class)))
                .thenReturn(List.<Object>of(Map.of(NODE, "2", "node-2", "3")));

        assertEquals(5, counter.totals(List.of(ROOM)).get(ROOM));
        assertEquals(5, counter.totals(List.of(ROOM)).get(ROOM));

        verify(redis, times(1)).executePipelined(any(RedisCallback.class));
        verify(hash, never()).entries(anyString());
    }

    /** 空集合不发 Redis */
    @Test
    void totalsSkipsRedisForEmptyInput() {
        assertEquals(Map.of(), counter.totals(List.of()));
        verify(redis, never()).executePipelined(any(RedisCallback.class));
    }

    /** refresh 是显式回源，必须真的读 Redis */
    @Test
    void refreshReadsRedis() {
        when(hash.entries(KEY)).thenReturn(Map.of(NODE, "4"));

        assertEquals(4, counter.refresh(ROOM));
        verify(hash).entries(KEY);
    }

    /** 进房：一次 Lua（自增 + TTL）后缓存 +1，随后 total 读缓存，不再回源 HGETALL */
    @Test
    void joinAdjustsCachedCountWithoutReload() {
        when(redis.executePipelined(any(RedisCallback.class)))
                .thenReturn(List.<Object>of(Map.of(NODE, "2")));
        counter.totals(List.of(ROOM));
        when(redis.execute(any(), anyList(), any(), any())).thenReturn(3L);

        counter.join(ROOM);

        assertEquals(3, counter.total(ROOM));
        // 只发一次 Redis：自增与 TTL 续期在一个 Lua 脚本里完成
        verify(redis, times(1)).execute(any(), anyList(), any(), any());
        verify(hash, never()).increment(anyString(), any(), anyLong());
        verify(hash, never()).entries(anyString());
    }

    /** 离房：一次 Lua 完成自减 + 归零删 field + 续期；缓存 -1 不会减成负数 */
    @Test
    void leaveAdjustsCachedCountAndClampsAtZero() {
        when(redis.executePipelined(any(RedisCallback.class)))
                .thenReturn(List.<Object>of(Map.of(NODE, "1")));
        counter.totals(List.of(ROOM));
        when(redis.execute(any(), anyList(), any(), any())).thenReturn(0L);

        counter.leave(ROOM);

        assertEquals(0, counter.total(ROOM));
        verify(redis, times(1)).execute(any(), anyList(), any(), any());
        verify(hash, never()).increment(anyString(), any(), anyLong());
    }

    /** 缓存不存在时 join 不做加减，下次 total 自然回源 */
    @Test
    void joinWithoutCacheFallsBackToRedisOnNextRead() {
        when(hash.entries(KEY)).thenReturn(Map.of(NODE, "2"));
        when(redis.execute(any(), anyList(), any(), any())).thenReturn(2L);

        counter.join(ROOM);

        assertEquals(2, counter.total(ROOM));
        verify(hash).entries(KEY);
    }

    /** pipeline 失败：返回 0，不让列表/广播线程抛出 */
    @Test
    void totalsDegradesToZeroOnRedisFailure() {
        when(redis.executePipelined(any(RedisCallback.class)))
                .thenThrow(new IllegalStateException("redis down"));

        assertEquals(0, counter.totals(List.of(ROOM)).get(ROOM));
    }

    /** 回源失败：有缓存退回缓存值，无缓存返回 0 */
    @Test
    void refreshDegradesToCachedOrZeroOnFailure() {
        when(hash.entries(KEY)).thenThrow(new IllegalStateException("redis down"));

        assertEquals(0, counter.refresh(ROOM));
    }
}
