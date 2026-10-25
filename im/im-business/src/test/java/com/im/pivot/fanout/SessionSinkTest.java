package com.im.pivot.fanout;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SessionSink 单元测试：验证有界队列顺序发送、队列溢出丢最旧、慢客户端关闭标记。
 */
class SessionSinkTest {

    private WebSocketSession session(String id) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        return session;
    }

    @Test
    void sendsQueuedMessagesInOrder() throws Exception {
        WebSocketSession session = session("s1");
        SessionSink sink = new SessionSink(session, 8, 100);

        assertTrue(sink.offer(new TextMessage("1")));
        assertTrue(sink.offer(new TextMessage("2")));
        assertTrue(sink.offer(new TextMessage("3")));

        sink.drainBatch(8);

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(session, times(3)).sendMessage(captor.capture());
        List<TextMessage> sent = captor.getAllValues();
        assertEquals(List.of("1", "2", "3"), sent.stream().map(TextMessage::getPayload).toList());
        assertFalse(sink.isClosed());
    }

    @Test
    void dropsOldestMessageWhenQueueFull() throws Exception {
        WebSocketSession session = session("s1");
        SessionSink sink = new SessionSink(session, 2, 100);

        assertTrue(sink.offer(new TextMessage("1")));
        assertTrue(sink.offer(new TextMessage("2")));
        assertTrue(sink.offer(new TextMessage("3")));
        assertEquals(1, sink.droppedCount());

        sink.drainBatch(8);

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(session, times(2)).sendMessage(captor.capture());
        assertEquals(List.of("2", "3"), captor.getAllValues().stream().map(TextMessage::getPayload).toList());
    }

    @Test
    void requestsCloseAfterMaxDrops() {
        WebSocketSession session = session("s1");
        SessionSink sink = new SessionSink(session, 1, 2);

        assertTrue(sink.offer(new TextMessage("1")));
        assertTrue(sink.offer(new TextMessage("2")));
        assertFalse(sink.offer(new TextMessage("3")));

        assertTrue(sink.isCloseRequested());
        assertEquals(2, sink.droppedCount());
    }

    @Test
    void closesSessionWhenSendFails() throws Exception {
        WebSocketSession session = session("s1");
        doThrow(new IOException("boom")).when(session).sendMessage(any(TextMessage.class));
        SessionSink sink = new SessionSink(session, 8, 100);

        assertTrue(sink.offer(new TextMessage("1")));
        sink.drainBatch(1);

        assertTrue(sink.isClosed());
        verify(session).close(any(CloseStatus.class));
    }

    @Test
    void terminateStopsFurtherSends() throws Exception {
        WebSocketSession session = session("s1");
        SessionSink sink = new SessionSink(session, 8, 100);

        sink.terminate();

        assertFalse(sink.offer(new TextMessage("1")));
        sink.drainBatch(8);
        verify(session, times(0)).sendMessage(any(TextMessage.class));
    }

    @Test
    void drainBatchKeepsPerSessionOrderWithMultipleBatches() throws Exception {
        WebSocketSession session = session("s1");
        SessionSink sink = new SessionSink(session, 8, 100);

        for (int i = 1; i <= 5; i++) {
            sink.offer(new TextMessage(String.valueOf(i)));
        }
        sink.drainBatch(2);
        sink.drainBatch(2);
        sink.drainBatch(2);

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(session, times(5)).sendMessage(captor.capture());
        assertEquals(List.of("1", "2", "3", "4", "5"),
                captor.getAllValues().stream().map(TextMessage::getPayload).toList());
    }
}
