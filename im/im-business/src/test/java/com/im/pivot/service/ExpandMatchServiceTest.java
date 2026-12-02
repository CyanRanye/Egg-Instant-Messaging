package com.im.pivot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.ExpandMatchProperties;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.service.impl.ExpandMatchServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 扩列匹配：状态查询、入队结果与匹配资料解析。
 */
class ExpandMatchServiceTest {

    private ExpandMatchService newService(StringRedisTemplate redis) {
        return new ExpandMatchServiceImpl(redis, new ObjectMapper(), mock(NodeIdentity.class),
                new ExpandMatchProperties());
    }

    @Test
    @SuppressWarnings("unchecked")
    void queueStatusReturnsAheadCount() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), any(), any())).thenReturn("Q:79");

        ExpandMatchService service = newService(redis);
        try {
            ExpandMatchService.QueueStatus status = service.queueStatus("user-a");
            assertEquals(ExpandMatchService.QueueState.QUEUED, status.state());
            assertEquals(79, status.ahead());
        } finally {
            service.shutdown();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void enqueueReturnsFullWhenQueueCapacityReached() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(),
                any(), any(), any(), any(), any())).thenReturn(-1L);

        ExpandMatchService service = newService(redis);
        try {
            ExpandMatchService.EnqueueResult result =
                    service.enqueueAndStatus("user-a", "昵称A", "a.png", "北京", null);
            assertTrue(result.queueFull());
            assertEquals(ExpandMatchService.QueueState.ABSENT, result.status().state());
        } finally {
            service.shutdown();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void getPairReadsRelationWrittenByOtherNode() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get("im:expand:match:pair:user-a"))
                .thenReturn("{\"partnerId\":\"user-b\",\"partnerNodeId\":\"node-b\","
                        + "\"partnerNickname\":\"昵称B\",\"partnerAvatar\":\"b.png\",\"region\":\"广东\"}");

        ExpandMatchService service = newService(redis);
        try {
            ExpandMatchService.PairEntry pair = service.getPair("user-a");
            assertEquals("user-b", pair.partnerId());
            assertEquals("昵称B", pair.partnerNickname());
            assertEquals("b.png", pair.partnerAvatar());
            assertEquals("广东", pair.region());
            assertEquals("user-b", service.getMatchedUser("user-a"));
        } finally {
            service.shutdown();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void getPairReturnsNullWhenRelationExpired() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get("im:expand:match:pair:user-a")).thenReturn(null);

        ExpandMatchService service = newService(redis);
        try {
            assertNull(service.getMatchedUser("user-a"));
        } finally {
            service.shutdown();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void enqueueReturnsQueuePositionWhenPoolHasRoom() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        // 入队 5 参数 → 返回排名；补池 3 参数 → 无人补入；状态查询 2 参数 → 排队第 0 位
        when(redis.execute(any(RedisScript.class), anyList(),
                any(), any(), any(), any(), any())).thenReturn(1L);
        when(redis.execute(any(RedisScript.class), anyList(),
                any(), any(), any())).thenReturn("[]");
        when(redis.execute(any(RedisScript.class), anyList(),
                any(), any())).thenReturn("Q:0");

        ExpandMatchService service = newService(redis);
        try {
            ExpandMatchService.EnqueueResult result =
                    service.enqueueAndStatus("user-a", "昵称A", "a.png", "北京", null);
            assertTrue(!result.queueFull());
            assertEquals(ExpandMatchService.QueueState.QUEUED, result.status().state());
            assertEquals(0, result.status().ahead());
        } finally {
            service.shutdown();
        }
    }

    @Test
    void scanOutcomeParsesPairsAndEmptyExpiredArray() throws Exception {
        String json = "{\"pairs\":[{\"aId\":\"a\",\"aNickname\":\"昵称A\",\"aAvatar\":\"a.png\","
                + "\"aRegion\":\"北京\",\"aNodeId\":\"n1\","
                + "\"bId\":\"b\",\"bNickname\":\"昵称B\",\"bAvatar\":\"b.png\","
                + "\"bRegion\":\"广东\",\"bNodeId\":\"n2\"}],\"expired\":[]}";

        ExpandMatchService.ScanOutcome outcome = new ObjectMapper().readValue(
                json, ExpandMatchService.ScanOutcome.class);

        assertEquals(1, outcome.pairs().size());
        assertTrue(outcome.expired().isEmpty());
        assertEquals("a", outcome.pairs().get(0).aId());
        assertEquals("昵称B", outcome.pairs().get(0).bNickname());
        assertEquals("b.png", outcome.pairs().get(0).bAvatar());
        assertEquals("广东", outcome.pairs().get(0).bRegion());
    }

    @Test
    void scanOutcomeParsesEmptyPairsArray() throws Exception {
        ExpandMatchService.ScanOutcome outcome = new ObjectMapper().readValue(
                "{\"pairs\":[],\"expired\":[]}", ExpandMatchService.ScanOutcome.class);

        assertTrue(outcome.pairs().isEmpty());
        assertTrue(outcome.expired().isEmpty());
    }

    @Test
    void evictOutcomeParsesLuaJson() throws Exception {
        ExpandMatchServiceImpl.EvictOutcome outcome = new ObjectMapper().readValue(
                "{\"expired\":[\"x\"],\"poolRemoved\":2,\"queueRemoved\":1}",
                ExpandMatchServiceImpl.EvictOutcome.class);

        assertEquals(1, outcome.expired().size());
        assertEquals("x", outcome.expired().get(0));
        assertEquals(2, outcome.poolRemoved());
        assertEquals(1, outcome.queueRemoved());
    }
}
