package com.im.pivot.service;

import com.im.pivot.service.impl.IpRegionServiceImpl;
import com.im.pivot.util.IpRegionUtil;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * P0-2：批量读取 IP 属地。
 *
 * <p>验证「一页一次 MGET」、去重/空值过滤，以及 Redis 异常时与单条版本一致的降级语义。</p>
 */
class IpRegionServiceBatchTest {

    private static IpRegionServiceImpl serviceWith(RedisTemplate<String, Object> redis) {
        return new IpRegionServiceImpl(mock(IpRegionUtil.class), redis);
    }

    @SuppressWarnings("unchecked")
    private static ValueOperations<String, Object> valueOps(RedisTemplate<String, Object> redis) {
        ValueOperations<String, Object> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        return ops;
    }

    @Test
    void batchReadsOnceAndDeduplicatesUsernames() {
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        ValueOperations<String, Object> ops = valueOps(redis);
        when(ops.multiGet(anyList())).thenReturn(java.util.Arrays.asList("广东", null));

        Map<String, String> result = serviceWith(redis)
                .batchGetByUsernames(List.of("alice", "alice", " ", "", "bob"));

        assertEquals("广东", result.get("alice"));
        assertFalse(result.containsKey("bob"), "未命中的用户不应出现在结果中");
        // 只发一次 MGET，且空白/重复用户名被过滤后剩 alice、bob 两个 key
        verify(ops, times(1)).multiGet(org.mockito.ArgumentMatchers.argThat(keys -> keys.size() == 2));
    }

    @Test
    void emptyInputDoesNotTouchRedis() {
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);

        assertTrue(serviceWith(redis).batchGetByUsernames(List.of()).isEmpty());
        verifyNoInteractions(redis);
    }

    @Test
    void redisFailureDegradesToEmptyMap() {
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        ValueOperations<String, Object> ops = valueOps(redis);
        when(ops.multiGet(anyList())).thenThrow(new IllegalStateException("redis down"));

        assertTrue(serviceWith(redis).batchGetByUsernames(List.of("alice")).isEmpty());
    }
}
