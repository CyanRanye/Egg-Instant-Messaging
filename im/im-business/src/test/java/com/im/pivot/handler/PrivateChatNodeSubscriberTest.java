package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.service.PrivateAckMetrics;
import com.im.pivot.service.RedisMessagePublisher;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.DefaultMessage;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 节点定向投递订阅者测试。
 *
 * <p>重点覆盖 ack 与消息在「本节点没有该用户连接」时的不同处理：消息直接放弃（客户端拉历史），
 * ack 必须转广播兜底，否则会永久丢失。</p>
 */
class PrivateChatNodeSubscriberTest {

    private final PrivateChatHandler handler = mock(PrivateChatHandler.class);
    private final RedisMessagePublisher publisher = mock(RedisMessagePublisher.class);
    private final PrivateAckMetrics metrics = mock(PrivateAckMetrics.class);
    private final PrivateChatNodeSubscriber subscriber =
            new PrivateChatNodeSubscriber(handler, new ObjectMapper(), publisher, metrics);

    private DefaultMessage message(String json) {
        return new DefaultMessage("im:private:node:node-1".getBytes(StandardCharsets.UTF_8),
                json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void deliversBatchedPayloads() {
        when(handler.deliverBatchToLocal(eq("bob"), any(), any())).thenReturn(true);

        subscriber.onMessage(message(
                "{\"targetUser\":\"bob\",\"payloads\":[\"p1\",\"p2\"],\"unreadCount\":5}"), null);

        verify(handler).deliverBatchToLocal("bob", List.of("p1", "p2"), 5L);
        verifyNoInteractions(publisher);
    }

    @Test
    void deliversSinglePayloadForCompatibility() {
        when(handler.deliverToLocal(eq("bob"), anyString(), any())).thenReturn(true);

        subscriber.onMessage(message(
                "{\"targetUser\":\"bob\",\"payload\":\"p1\",\"unreadCount\":2}"), null);

        verify(handler).deliverToLocal("bob", "p1", 2L);
        verifyNoInteractions(publisher);
    }

    @Test
    void ignoresMalformedEvent() {
        subscriber.onMessage(message("not-json"), null);

        verifyNoInteractions(handler);
    }

    /**
     * 路由指向本节点、但发送者的连接实际不在这台（多连接 / 路由短暂错配）：
     * ack 必须转广播兜底，否则发送方永远等不到回执。
     */
    @Test
    void ackFallsBackToBroadcastWhenNoLocalSession() {
        when(handler.deliverBatchToLocal(eq("bob"), any(), any())).thenReturn(false);

        subscriber.onMessage(message(
                "{\"targetUser\":\"bob\",\"payloads\":[\"ack-1\"],\"ack\":true}"), null);

        verify(publisher).publishToUser("private_ack", "bob", "ack-1");
        verify(metrics).onAckLocalMiss();
    }

    /** 消息帧投不到不广播：接收方不在这台属于正常情况，上线后走历史拉取。 */
    @Test
    void messageDoesNotFallbackWhenNoLocalSession() {
        when(handler.deliverBatchToLocal(eq("bob"), any(), any())).thenReturn(false);

        subscriber.onMessage(message(
                "{\"targetUser\":\"bob\",\"payloads\":[\"msg-1\"],\"unreadCount\":3}"), null);

        verify(publisher, never()).publishToUser(anyString(), anyString(), anyString());
        verify(metrics, never()).onAckLocalMiss();
    }

    /** 单条格式的 ack 同样要兜底。 */
    @Test
    void singleAckFallsBackWhenNoLocalSession() {
        when(handler.deliverToLocal(eq("bob"), anyString(), any())).thenReturn(false);

        subscriber.onMessage(message(
                "{\"targetUser\":\"bob\",\"payload\":\"ack-2\",\"ack\":true}"), null);

        verify(publisher).publishToUser("private_ack", "bob", "ack-2");
        verify(metrics).onAckLocalMiss();
    }

    /** 广播兜底本身失败时不能抛出，否则整批消息会被重复消费。 */
    @Test
    void broadcastFailureDoesNotThrow() {
        when(handler.deliverBatchToLocal(eq("bob"), any(), any())).thenReturn(false);
        doThrow(new IllegalStateException("redis down"))
                .when(publisher).publishToUser(anyString(), anyString(), anyString());

        subscriber.onMessage(message(
                "{\"targetUser\":\"bob\",\"payloads\":[\"ack-3\"],\"ack\":true}"), null);

        verify(metrics).onAckLocalMiss();
    }
}
