package com.im.pivot.service;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 未读数服务测试：Redis 命中、miss 回源小表、批量 multiGet、增量先落库。
 */
class UnreadCountServiceTest {

    @SuppressWarnings("unchecked")
    private ValueOperations<String, String> valueOps(StringRedisTemplate redis) {
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        return ops;
    }

    @Test
    void getTotalUsesRedisWhenPresent() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = valueOps(redis);
        ConversationUnreadService unread = mock(ConversationUnreadService.class);
        when(ops.get("im:unread:total:1")).thenReturn("5");

        UnreadCountService service = new UnreadCountService(redis, unread);

        assertEquals(5L, service.getTotal(1L));
        verify(unread, never()).totalOf(any());
    }

    @Test
    void getTotalFallsBackToConversationTableOnMiss() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = valueOps(redis);
        ConversationUnreadService unread = mock(ConversationUnreadService.class);
        when(ops.get("im:unread:total:1")).thenReturn(null);
        when(unread.totalOf(1L)).thenReturn(7L);

        UnreadCountService service = new UnreadCountService(redis, unread);

        assertEquals(7L, service.getTotal(1L));
        verify(ops).set(eq("im:unread:total:1"), eq("7"), any(Duration.class));
    }

    @Test
    void getConversationsUsesMultiGetAndBulkFallback() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = valueOps(redis);
        ConversationUnreadService unread = mock(ConversationUnreadService.class);

        List<String> keys = List.of("im:unread:conv:1:2", "im:unread:conv:1:3");
        when(ops.multiGet(keys)).thenReturn(java.util.Arrays.asList("3", null));
        when(unread.countsOf(1L, List.of(3L))).thenReturn(Map.of(3L, 4L));

        UnreadCountService service = new UnreadCountService(redis, unread);

        Map<Long, Long> counts = service.getConversations(1L, List.of(2L, 3L));

        assertEquals(3L, counts.get(2L));
        assertEquals(4L, counts.get(3L));
        verify(ops).set(eq("im:unread:conv:1:3"), eq("4"), any(Duration.class));
    }

    @Test
    void incrementBatchPersistsToConversationTable() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ConversationUnreadService unread = mock(ConversationUnreadService.class);

        List<ConversationUnreadService.Delta> deltas = List.of(
                new ConversationUnreadService.Delta(1L, 2L, 3));

        UnreadCountService service = new UnreadCountService(redis, unread);
        service.incrementBatch(deltas);

        verify(unread).incrementBatch(deltas);
    }

    @Test
    void incrementBatchPropagatesDatabaseFailureForMqRetry() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ConversationUnreadService unread = mock(ConversationUnreadService.class);
        List<ConversationUnreadService.Delta> deltas = List.of(
                new ConversationUnreadService.Delta(1L, 2L, 3));
        doThrow(new IllegalStateException("db down")).when(unread).incrementBatch(anyList());

        UnreadCountService service = new UnreadCountService(redis, unread);

        assertThrows(IllegalStateException.class, () -> service.incrementBatch(deltas));
    }
}
