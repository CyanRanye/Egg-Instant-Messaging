package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.mq.MqLocalLagRegistry;
import com.im.pivot.fanout.WorldFanoutEngine;
import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 群聊扩散消费者单元测试：确认按 group:{id} 频道分组批量入队，不在 MQ 线程里直接写 socket。
 */
class GroupChatFanoutConsumerTest {

    private final WorldFanoutEngine fanoutEngine = mock(WorldFanoutEngine.class);
    private final GroupChatFanoutConsumer consumer =
            new GroupChatFanoutConsumer(fanoutEngine, new ObjectMapper(), mock(NodeIdentity.class),
                    new MqLocalLagRegistry());

    private static MessageExt ext(String body) {
        MessageExt message = new MessageExt();
        message.setBody(body.getBytes(StandardCharsets.UTF_8));
        return message;
    }

    @Test
    void routesSingleFanoutMessageToGroupChannel() {
        consumer.onMessage(ext("{\"targetGroup\":42,\"payload\":\"{\\\"type\\\":\\\"message\\\"}\"}"));

        verify(fanoutEngine).broadcastBatch("group:42", List.of("{\"type\":\"message\"}"));
    }

    @Test
    void mergesBatchMessageIntoOneCallPerGroup() {
        String body = "{\"batch\":true,\"items\":["
                + "{\"targetGroup\":7,\"payload\":\"a\"},"
                + "{\"targetGroup\":7,\"payload\":\"b\"},"
                + "{\"targetGroup\":9,\"payload\":\"c\"}]}";

        consumer.onMessage(ext(body));

        // 同一个群的两条合并成一次调用：连接集合只遍历一次
        verify(fanoutEngine).broadcastBatch("group:7", List.of("a", "b"));
        verify(fanoutEngine).broadcastBatch("group:9", List.of("c"));
    }

    @Test
    void dropsPoisonMessageWithoutFanout() {
        consumer.onMessage(ext("not-a-json"));
        consumer.onMessage(ext("{\"targetGroup\":1}"));
        consumer.onMessage(ext("{\"batch\":true,\"items\":[{\"payload\":\"x\"}]}"));

        verify(fanoutEngine, never()).broadcastBatch(eq("group:1"), anyList());
    }

    @Test
    @SuppressWarnings("unchecked")
    void splitsOversizedChannelBatchIntoWindows() {
        // 同一群 40 条：按 32 条一个窗口切成 32 + 8，避免一次压垮单连接队列
        StringBuilder body = new StringBuilder("{\"batch\":true,\"items\":[");
        for (int i = 0; i < 40; i++) {
            if (i > 0) body.append(',');
            body.append("{\"targetGroup\":5,\"payload\":\"p").append(i).append("\"}");
        }
        body.append("]}");

        consumer.onMessage(ext(body.toString()));

        ArgumentCaptor<List<String>> captor = ArgumentCaptor.forClass(List.class);
        verify(fanoutEngine, times(2)).broadcastBatch(eq("group:5"), captor.capture());
        assertEquals(32, captor.getAllValues().get(0).size());
        assertEquals(8, captor.getAllValues().get(1).size());
        assertEquals("p0", captor.getAllValues().get(0).get(0));
        assertEquals("p39", captor.getAllValues().get(1).get(7));
    }
}
