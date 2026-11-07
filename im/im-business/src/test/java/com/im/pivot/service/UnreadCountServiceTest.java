package com.im.pivot.service;

import com.im.pivot.repository.ConversationUnreadRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.impl.ConversationUnreadServiceImpl;
import com.im.pivot.service.impl.UnreadCountServiceImpl;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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

    /** 多会话同批累加：一次 batchUpdate 覆盖所有会话行，不是每个会话一次 UPDATE */
    @SuppressWarnings("unchecked")
    @Test
    void incrementBatchWritesAllConversationsInOneBatchUpdate() {
        ConversationUnreadRepository repository = mock(ConversationUnreadRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);

        ConversationUnreadServiceImpl service =
                new ConversationUnreadServiceImpl(repository, userRepository, jdbcTemplate);
        service.incrementBatch(List.of(
                new ConversationUnreadService.Delta(1L, 2L, 3),
                new ConversationUnreadService.Delta(1L, 3L, 1),
                new ConversationUnreadService.Delta(4L, 5L, 2)));

        ArgumentCaptor<List<Object[]>> captor = ArgumentCaptor.forClass(List.class);
        verify(jdbcTemplate, times(1)).batchUpdate(anyString(), captor.capture());
        assertEquals(3, captor.getValue().size());
    }

    /** 同一批同一会话只有一条 Delta：聚合后不应产生重复的 UPSERT 行 */
    @Test
    void incrementBatchSkipsInvalidDeltas() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);

        ConversationUnreadServiceImpl service = new ConversationUnreadServiceImpl(
                mock(ConversationUnreadRepository.class), mock(UserRepository.class), jdbcTemplate);
        service.incrementBatch(List.of(
                new ConversationUnreadService.Delta(null, 2L, 1),
                new ConversationUnreadService.Delta(1L, null, 1),
                new ConversationUnreadService.Delta(1L, 2L, 0)));

        verify(jdbcTemplate, never()).batchUpdate(anyString(), anyList());
    }

    /** 排序写入：并发批次按同一顺序获取行锁，消除 UPSERT 交叉死锁（压测 3,210 批死锁的修复） */
    @SuppressWarnings("unchecked")
    @Test
    void incrementBatchSortsArgsByPrimaryKeyOrder() {
        ConversationUnreadRepository repository = mock(ConversationUnreadRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);

        ConversationUnreadServiceImpl service =
                new ConversationUnreadServiceImpl(repository, userRepository, jdbcTemplate);
        service.incrementBatch(List.of(
                new ConversationUnreadService.Delta(9L, 1L, 1),
                new ConversationUnreadService.Delta(2L, 8L, 1),
                new ConversationUnreadService.Delta(2L, 3L, 1),
                new ConversationUnreadService.Delta(9L, 0L, 1)));

        ArgumentCaptor<List<Object[]>> captor = ArgumentCaptor.forClass(List.class);
        verify(jdbcTemplate, times(1)).batchUpdate(anyString(), captor.capture());
        List<Object[]> args = captor.getValue();
        assertEquals(4, args.size());
        // (2,3) (2,8) (9,0) (9,1)：按 (receiver_id, sender_id) 主键升序，乱序输入被重排
        assertEquals(2L, args.get(0)[0]);
        assertEquals(3L, args.get(0)[1]);
        assertEquals(2L, args.get(1)[0]);
        assertEquals(8L, args.get(1)[1]);
        assertEquals(9L, args.get(2)[0]);
        assertEquals(0L, args.get(2)[1]);
        assertEquals(9L, args.get(3)[0]);
        assertEquals(1L, args.get(3)[1]);
    }
}
