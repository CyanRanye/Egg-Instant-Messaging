package com.im.pivot.handler;

import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 幂等查询触发条件：只有含重投消息的批次才查标记，首次投递批次直接跳过（省一次 Redis 往返）。
 */
class PrivateChatPersistenceConsumerDedupTest {

    private MessageExt msg(int reconsumeTimes) {
        MessageExt m = new MessageExt();
        m.setReconsumeTimes(reconsumeTimes);
        return m;
    }

    @Test
    void firstDeliveryBatchSkipsDedupCheck() {
        assertFalse(PrivateChatPersistenceConsumer.shouldCheckDedup(
                List.of(msg(0), msg(0), msg(0))));
    }

    @Test
    void redeliveredBatchNeedsDedupCheck() {
        assertTrue(PrivateChatPersistenceConsumer.shouldCheckDedup(
                List.of(msg(0), msg(2))));
    }

    @Test
    void emptyOrNullBatchSkipsCheck() {
        assertFalse(PrivateChatPersistenceConsumer.shouldCheckDedup(List.of()));
        assertFalse(PrivateChatPersistenceConsumer.shouldCheckDedup(null));
    }
}
