package com.im.pivot.handler;

import com.im.pivot.model.PrivateChatMqMessage;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 未读增量聚合测试。
 *
 * <p>覆盖的是一类「静默失效」：{@code conversation_unread} 只在消费端被写入，
 * 一旦这里不产生增量，接口不报错、日志无异常，只是收件方永远没有红点——
 * 排查成本极高，所以必须有断言兜住。</p>
 */
class PrivateChatPersistenceConsumerUnreadTest {

    private PrivateChatMqMessage msg(Long senderId, Long receiverId) {
        PrivateChatMqMessage m = new PrivateChatMqMessage();
        m.setSenderId(senderId);
        m.setReceiverId(receiverId);
        return m;
    }

    @Test
    void aggregatesSameConversationIntoOneDelta() {
        Map<PrivateChatPersistenceConsumer.ConversationKey, Long> increments = new HashMap<>();

        PrivateChatPersistenceConsumer.accumulateUnread(msg(2L, 1L), increments);
        PrivateChatPersistenceConsumer.accumulateUnread(msg(2L, 1L), increments);
        PrivateChatPersistenceConsumer.accumulateUnread(msg(2L, 1L), increments);

        assertEquals(1, increments.size());
        assertEquals(3L, increments.values().iterator().next());
    }

    @Test
    void keepsSeparateCounterPerSender() {
        Map<PrivateChatPersistenceConsumer.ConversationKey, Long> increments = new HashMap<>();

        PrivateChatPersistenceConsumer.accumulateUnread(msg(2L, 1L), increments);
        PrivateChatPersistenceConsumer.accumulateUnread(msg(3L, 1L), increments);

        assertEquals(2, increments.size());
        assertEquals(2L, increments.values().stream().mapToLong(Long::longValue).sum());
    }

    /** 未读属于接收方：key 必须是 (接收者, 发送者)，写反会让发送者自己冒红点 */
    @Test
    void keyIsReceiverThenSender() {
        Map<PrivateChatPersistenceConsumer.ConversationKey, Long> increments = new HashMap<>();

        PrivateChatPersistenceConsumer.accumulateUnread(msg(2L, 1L), increments);

        PrivateChatPersistenceConsumer.ConversationKey key = increments.keySet().iterator().next();
        assertEquals(1L, key.receiverId());
        assertEquals(2L, key.senderId());
    }

    @Test
    void ignoresMessagesWithoutIds() {
        Map<PrivateChatPersistenceConsumer.ConversationKey, Long> increments = new HashMap<>();

        PrivateChatPersistenceConsumer.accumulateUnread(msg(null, 1L), increments);
        PrivateChatPersistenceConsumer.accumulateUnread(msg(2L, null), increments);
        PrivateChatPersistenceConsumer.accumulateUnread(null, increments);

        assertTrue(increments.isEmpty());
    }

    /** 自己发给自己不计未读，否则自己给自己刷红点 */
    @Test
    void ignoresSelfMessage() {
        Map<PrivateChatPersistenceConsumer.ConversationKey, Long> increments = new HashMap<>();

        PrivateChatPersistenceConsumer.accumulateUnread(msg(1L, 1L), increments);

        assertTrue(increments.isEmpty());
    }
}
