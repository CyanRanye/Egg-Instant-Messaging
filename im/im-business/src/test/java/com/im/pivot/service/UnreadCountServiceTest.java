package com.im.pivot.service;

import com.im.pivot.service.impl.UnreadCountServiceImpl;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 未读数服务测试：小表是唯一事实源——读直接查小表、写先落小表、总数取小表 SUM。
 * Redis 缓存层已退役（脏缓存会让红点显示与数据库不符的数字）。
 */
class UnreadCountServiceTest {

    @Test
    void getTotalReadsConversationTableDirectly() {
        ConversationUnreadService unread = mock(ConversationUnreadService.class);
        when(unread.totalOf(1L)).thenReturn(7L);

        UnreadCountService service = new UnreadCountServiceImpl(unread);

        assertEquals(7L, service.getTotal(1L));
    }

    @Test
    void getConversationReadsConversationTableDirectly() {
        ConversationUnreadService unread = mock(ConversationUnreadService.class);
        when(unread.countOf(1L, 2L)).thenReturn(3L);

        UnreadCountService service = new UnreadCountServiceImpl(unread);

        assertEquals(3L, service.getConversation(1L, 2L));
    }

    @Test
    void getConversationsFillsMissingContactsAsZero() {
        ConversationUnreadService unread = mock(ConversationUnreadService.class);
        when(unread.countsOf(1L, List.of(2L, 3L))).thenReturn(Map.of(2L, 5L));

        UnreadCountService service = new UnreadCountServiceImpl(unread);

        Map<Long, Long> counts = service.getConversations(1L, List.of(2L, 3L));
        assertEquals(5L, counts.get(2L));
        assertEquals(0L, counts.get(3L));
    }

    @Test
    void incrementBatchPersistsToConversationTableAndSumsTotal() {
        ConversationUnreadService unread = mock(ConversationUnreadService.class);
        List<ConversationUnreadService.Delta> deltas = List.of(
                new ConversationUnreadService.Delta(1L, 2L, 3));
        when(unread.totalOf(1L)).thenReturn(9L);

        UnreadCountService service = new UnreadCountServiceImpl(unread);
        Map<Long, Long> totals = service.incrementBatch(deltas);

        verify(unread).incrementBatch(deltas);
        assertEquals(9L, totals.get(1L));
    }

    @Test
    void incrementBatchPropagatesDatabaseFailureForMqRetry() {
        ConversationUnreadService unread = mock(ConversationUnreadService.class);
        List<ConversationUnreadService.Delta> deltas = List.of(
                new ConversationUnreadService.Delta(1L, 2L, 3));
        doThrow(new IllegalStateException("db down")).when(unread).incrementBatch(anyList());

        UnreadCountService service = new UnreadCountServiceImpl(unread);

        assertThrows(IllegalStateException.class, () -> service.incrementBatch(deltas));
        // 落库失败时不应再读总数
        verify(unread, never()).totalOf(any());
    }

    @Test
    void clearConversationOnlyTouchesConversationTable() {
        ConversationUnreadService unread = mock(ConversationUnreadService.class);

        UnreadCountService service = new UnreadCountServiceImpl(unread);
        service.clearConversation(1L, 2L);

        verify(unread).clearConversation(1L, 2L);
    }
}

