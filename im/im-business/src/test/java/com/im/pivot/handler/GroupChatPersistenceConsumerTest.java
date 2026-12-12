package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.entity.ChatGroupMessage;
import com.im.pivot.mq.MqSendGate;
import com.im.pivot.repository.ChatGroupMessageRepository;
import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P0-3：群聊批量落库。
 *
 * <p>覆盖三条关键路径：① 整批一次 batchUpdate；② 重复键时退化为逐条写入而不是整批重投；
 * ③ 批量写入后按 clientId 回填自增 ID，保证扩散帧 ID 与落库行一致。</p>
 */
class GroupChatPersistenceConsumerTest {

    private final ChatGroupMessageRepository messageRepository = mock(ChatGroupMessageRepository.class);
    private final MqSendGate mqSendGate = mock(MqSendGate.class);
    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
    private final GroupChatPersistenceConsumer consumer = new GroupChatPersistenceConsumer(
            messageRepository,
            mqSendGate,
            new ObjectMapper(),
            transactionTemplate,
            mock(NodeIdentity.class),
            jdbcTemplate);

    @Test
    void writesWholeBatchInSingleBatchUpdateAndBackfillsIds() throws Exception {
        stubTransaction();
        when(messageRepository.findByClientIdIn(any()))
                // 第一次：落库前查重（都未落库）
                .thenReturn(List.of())
                // 第二次：批量写入后回填自增 ID
                .thenReturn(List.of(saved(101L, 7L, "c1"), saved(102L, 7L, "c2"), saved(103L, 7L, "c3")));
        when(jdbcTemplate.batchUpdate(anyString(), anyList())).thenReturn(new int[]{1, 1, 1});

        consumer.handleBatch(List.of(
                messageExt("c1", 7L, 11L),
                messageExt("c2", 7L, 12L),
                messageExt("c3", 7L, 13L)));

        verify(jdbcTemplate, times(1)).batchUpdate(anyString(),
                org.mockito.ArgumentMatchers.argThat((List<Object[]> args) -> args.size() == 3));
        verify(messageRepository, times(2)).findByClientIdIn(any());
        verify(mqSendGate, times(1)).sendAsync(any(), anyString(), any(), any());
    }

    @Test
    void duplicateKeyFallsBackToRowByRowInsteadOfWholeBatchRetry() throws Exception {
        stubTransaction();
        when(messageRepository.findByClientIdIn(any()))
                .thenReturn(List.of())
                .thenReturn(List.of(saved(101L, 7L, "c1"), saved(102L, 7L, "c2"), saved(103L, 7L, "c3")));
        when(jdbcTemplate.batchUpdate(anyString(), anyList()))
                .thenThrow(new DuplicateKeyException("duplicate clientId"));
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(1);

        consumer.handleBatch(List.of(
                messageExt("c1", 7L, 11L),
                messageExt("c2", 7L, 12L),
                messageExt("c3", 7L, 13L)));

        // 整批失败后逐条重试，重复行由 insertEachSkipDuplicate 吞掉
        verify(jdbcTemplate, times(3)).update(anyString(), any(Object[].class));
        verify(jdbcTemplate, never()).batchUpdate(anyString(),
                org.mockito.ArgumentMatchers.argThat((List<Object[]> args) -> args.size() > 3));
    }

    @Test
    void existingMessageIsOnlyRepublishedNotReinserted() throws Exception {
        when(messageRepository.findByClientIdIn(any()))
                .thenReturn(List.of(saved(201L, 8L, "dup")));

        consumer.handleBatch(List.of(messageExt("dup", 8L, 21L)));

        verify(jdbcTemplate, never()).batchUpdate(anyString(), anyList());
        verify(mqSendGate, times(1)).sendAsync(any(), anyString(), any(), any());
    }

    @Test
    void sentTimeComesFromPayloadNotFromConsumeTime() throws Exception {
        stubTransaction();
        when(messageRepository.findByClientIdIn(any()))
                .thenReturn(List.of())
                .thenReturn(List.of(saved(101L, 7L, "c-sent")));
        when(jdbcTemplate.batchUpdate(anyString(), anyList())).thenReturn(new int[]{1});

        // 消费端拿到的是发送端时间，即使这条消息在 MQ 里积压过也不能变成消费时刻
        consumer.handleBatch(List.of(messageExtWithSentTime("c-sent", 7L, 11L, "2026-12-13T09:15:30.123")));

        verify(jdbcTemplate, times(1)).batchUpdate(anyString(),
                org.mockito.ArgumentMatchers.argThat((List<Object[]> args) ->
                        "2026-12-13 09:15:30.123".equals(args.get(0)[7])));
    }

    @Test
    void missingSentTimeFallsBackToNowSoMessageIsNotLost() throws Exception {
        stubTransaction();
        when(messageRepository.findByClientIdIn(any()))
                .thenReturn(List.of())
                .thenReturn(List.of(saved(101L, 7L, "c-old")));
        when(jdbcTemplate.batchUpdate(anyString(), anyList())).thenReturn(new int[]{1});

        // 积压中的旧消息没有 sentTime 字段：回退当前时间，仍然要落库
        consumer.handleBatch(List.of(messageExt("c-old", 7L, 11L)));

        verify(jdbcTemplate, times(1)).batchUpdate(anyString(),
                org.mockito.ArgumentMatchers.argThat((List<Object[]> args) -> {
                    String bound = (String) args.get(0)[7];
                    if (bound == null) {
                        return false;
                    }
                    LocalDateTime parsed = LocalDateTime.parse(bound, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"));
                    return Math.abs(Duration.between(parsed, LocalDateTime.now()).getSeconds()) < 60;
                }));
    }

    // ==================== 辅助 ====================

    @SuppressWarnings("unchecked")
    private void stubTransaction() {
        doAnswer(invocation -> {
            Consumer<org.springframework.transaction.TransactionStatus> action = invocation.getArgument(0);
            action.accept(null);
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
    }

    private static MessageExt messageExt(String clientId, Long groupId, Long senderId) throws Exception {
        return messageExtWithSentTime(clientId, groupId, senderId, null);
    }

    private static MessageExt messageExtWithSentTime(String clientId, Long groupId, Long senderId,
                                                     String sentTime) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("groupId", groupId);
        body.put("senderId", senderId);
        body.put("clientId", clientId);
        body.put("sender", "bench");
        body.put("senderNickname", "bench");
        body.put("content", "hello");
        body.put("msgType", ChatGroupMessage.TYPE_TEXT);
        if (sentTime != null) {
            body.put("sentTime", sentTime);
        }

        MessageExt message = new MessageExt();
        message.setBody(new ObjectMapper().writeValueAsString(body).getBytes(StandardCharsets.UTF_8));
        return message;
    }

    private static ChatGroupMessage saved(Long id, Long groupId, String clientId) {
        ChatGroupMessage message = new ChatGroupMessage();
        message.setId(id);
        message.setGroupId(groupId);
        message.setClientId(clientId);
        message.setSenderId(1L);
        message.setContent("hello");
        message.setMsgType(ChatGroupMessage.TYPE_TEXT);
        message.setSentTime(LocalDateTime.now());
        return message;
    }
}
