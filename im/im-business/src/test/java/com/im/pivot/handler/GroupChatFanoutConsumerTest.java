package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.fanout.WorldFanoutEngine;
import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 群聊扩散消费者单元测试：确认只按 group:{id} 频道入队，不在 MQ 线程里直接写 socket。
 */
class GroupChatFanoutConsumerTest {

    @Test
    void routesFanoutMessageToGroupChannel() {
        WorldFanoutEngine fanoutEngine = mock(WorldFanoutEngine.class);
        GroupChatFanoutConsumer consumer = new GroupChatFanoutConsumer(fanoutEngine, new ObjectMapper());

        MessageExt message = new MessageExt();
        message.setBody(("{\"targetGroup\":42,\"payload\":\"{\\\"type\\\":\\\"message\\\"}\"}")
                .getBytes(StandardCharsets.UTF_8));

        consumer.onMessage(message);

        verify(fanoutEngine).broadcast("group:42", "{\"type\":\"message\"}");
    }
}
