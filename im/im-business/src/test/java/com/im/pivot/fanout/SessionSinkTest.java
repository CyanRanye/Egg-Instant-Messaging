package com.im.pivot.fanout;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SessionSink 单元测试。
 *
 * <p>覆盖两块：</p>
 * <ul>
 *   <li>有界队列基础行为：顺序发送、溢出丢最旧、阈值关闭、写失败关闭、terminate；</li>
 *   <li>出队合并：同频道连续消息合成一帧，且<b>只合并已在队列里的消息、不等待</b>。</li>
 * </ul>
 */
class SessionSinkTest {

    private WebSocketSession session(String id) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        return session;
    }

    /** 声明支持合批（握手串带 batch=1）的会话 */
    private WebSocketSession batchSession(String id) {
        WebSocketSession session = session(id);
        Map<String, Object> attrs = new HashMap<>();
        attrs.put("frameBatch", Boolean.TRUE);
        when(session.getAttributes()).thenReturn(attrs);
        return session;
    }

    private static SessionSink.Slot slot(String channel, String payload) {
        return new SessionSink.Slot(channel, payload, true);
    }

    // ==================== 有界队列基础行为 ====================

    @Test
    void sendsQueuedMessagesInOrder() throws Exception {
        WebSocketSession session = session("s1");
        SessionSink sink = new SessionSink(session, 8, 100);

        assertTrue(sink.offer(new SessionSink.Slot(null, "1", false)));
        assertTrue(sink.offer(new SessionSink.Slot(null, "2", false)));
        assertTrue(sink.offer(new SessionSink.Slot(null, "3", false)));

        sink.drainBatch(8, false);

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

        assertTrue(sink.offer(new SessionSink.Slot(null, "1", false)));
        assertTrue(sink.offer(new SessionSink.Slot(null, "2", false)));
        assertTrue(sink.offer(new SessionSink.Slot(null, "3", false)));
        assertEquals(1, sink.droppedCount());

        sink.drainBatch(8, false);

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(session, times(2)).sendMessage(captor.capture());
        assertEquals(List.of("2", "3"), captor.getAllValues().stream().map(TextMessage::getPayload).toList());
    }

    @Test
    void requestsCloseAfterMaxDrops() {
        WebSocketSession session = session("s1");
        SessionSink sink = new SessionSink(session, 1, 2);

        assertTrue(sink.offer(new SessionSink.Slot(null, "1", false)));
        assertTrue(sink.offer(new SessionSink.Slot(null, "2", false)));
        assertFalse(sink.offer(new SessionSink.Slot(null, "3", false)));

        assertTrue(sink.isCloseRequested());
        assertEquals(2, sink.droppedCount());
    }

    @Test
    void closesSessionWhenSendFails() throws Exception {
        WebSocketSession session = session("s1");
        doThrow(new IOException("boom")).when(session).sendMessage(any(TextMessage.class));
        SessionSink sink = new SessionSink(session, 8, 100);

        assertTrue(sink.offer(new SessionSink.Slot(null, "1", false)));
        sink.drainBatch(1, false);

        assertTrue(sink.isClosed());
        verify(session).close(any(CloseStatus.class));
    }

    @Test
    void terminateStopsFurtherSends() throws Exception {
        WebSocketSession session = session("s1");
        SessionSink sink = new SessionSink(session, 8, 100);

        sink.terminate();

        assertFalse(sink.offer(new SessionSink.Slot(null, "1", false)));
        sink.drainBatch(8, false);
        verify(session, times(0)).sendMessage(any(TextMessage.class));
    }

    @Test
    void drainBatchKeepsPerSessionOrderWithMultipleBatches() throws Exception {
        WebSocketSession session = session("s1");
        SessionSink sink = new SessionSink(session, 8, 100);

        for (int i = 1; i <= 5; i++) {
            sink.offer(new SessionSink.Slot(null, String.valueOf(i), false));
        }
        sink.drainBatch(2, false);
        sink.drainBatch(2, false);
        sink.drainBatch(2, false);

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(session, times(5)).sendMessage(captor.capture());
        assertEquals(List.of("1", "2", "3", "4", "5"),
                captor.getAllValues().stream().map(TextMessage::getPayload).toList());
    }

    // ==================== 出队合并 ====================

    /** 同频道的多条消息在出队时合成一帧，且不产生任何等待 */
    @Test
    void 同频道消息出队时合成一帧() throws Exception {
        WebSocketSession session = batchSession("s1");
        List<String> sent = new ArrayList<>();
        doAnswer(inv -> {
            sent.add(((TextMessage) inv.getArgument(0)).getPayload());
            return null;
        }).when(session).sendMessage(any(TextMessage.class));
        SessionSink sink = new SessionSink(session, 64, 500);

        sink.offer(slot("world", "{\"a\":1}"));
        sink.offer(slot("world", "{\"a\":2}"));
        sink.offer(slot("world", "{\"a\":3}"));

        SessionSink.DrainResult result = sink.drainBatch(32, true);

        assertEquals(1, sent.size(), "三条消息应合成一帧");
        String frame = sent.get(0);
        assertTrue(frame.contains("\"type\":\"frame_batch\""), frame);
        assertTrue(frame.contains("\"count\":3"), frame);
        assertTrue(frame.contains("{\"a\":1}") && frame.contains("{\"a\":3}"), frame);
        assertEquals(1, result.frames());
        assertEquals(1, result.mergedFrames());
        assertEquals(3, result.mergedMessages());
    }

    /** 跨频道的消息不混进同一个合批帧：客户端按频道区分处理逻辑，混装会串台 */
    @Test
    void 跨频道消息不合并() throws Exception {
        WebSocketSession session = batchSession("s1");
        List<String> sent = new ArrayList<>();
        doAnswer(inv -> {
            sent.add(((TextMessage) inv.getArgument(0)).getPayload());
            return null;
        }).when(session).sendMessage(any(TextMessage.class));
        SessionSink sink = new SessionSink(session, 64, 500);

        sink.offer(slot("world", "{\"a\":1}"));
        sink.offer(slot("group:9", "{\"g\":1}"));
        sink.offer(slot("world", "{\"a\":2}"));

        SessionSink.DrainResult result = sink.drainBatch(32, true);

        assertEquals(3, sent.size(), "三个频道段各自成组，均为单条，应逐条写");
        assertEquals(0, result.mergedFrames());
        assertEquals("{\"a\":1}", sent.get(0));
        assertEquals("{\"g\":1}", sent.get(1));
        assertEquals("{\"a\":2}", sent.get(2));
    }

    /** 不可合并的槽位（控制消息、历史补发、已是合批帧的内容）永远逐条写 */
    @Test
    void 不可合并槽位不参与合并() throws Exception {
        WebSocketSession session = batchSession("s1");
        List<String> sent = new ArrayList<>();
        doAnswer(inv -> {
            sent.add(((TextMessage) inv.getArgument(0)).getPayload());
            return null;
        }).when(session).sendMessage(any(TextMessage.class));
        SessionSink sink = new SessionSink(session, 64, 500);

        sink.offer(new SessionSink.Slot("world", "{\"c\":1}", false));
        sink.offer(new SessionSink.Slot("world", "{\"c\":2}", false));

        SessionSink.DrainResult result = sink.drainBatch(32, true);

        assertEquals(2, sent.size());
        assertEquals(0, result.mergedFrames());
        assertEquals("{\"c\":1}", sent.get(0));
        assertEquals("{\"c\":2}", sent.get(1));
    }

    /** 队列里只有一条时原样写出，不套合批外壳 */
    @Test
    void 单条消息保持原帧() throws Exception {
        WebSocketSession session = batchSession("s1");
        List<String> sent = new ArrayList<>();
        doAnswer(inv -> {
            sent.add(((TextMessage) inv.getArgument(0)).getPayload());
            return null;
        }).when(session).sendMessage(any(TextMessage.class));
        SessionSink sink = new SessionSink(session, 64, 500);

        sink.offer(slot("world", "{\"s\":1}"));

        sink.drainBatch(32, true);

        assertEquals(1, sent.size());
        assertEquals("{\"s\":1}", sent.get(0));
    }

    /** 引擎级开关关闭时整体退回逐条，绝不产生 frame_batch */
    @Test
    void 合批开关关闭时逐条发送() throws Exception {
        WebSocketSession session = batchSession("s1");
        List<String> sent = new ArrayList<>();
        doAnswer(inv -> {
            sent.add(((TextMessage) inv.getArgument(0)).getPayload());
            return null;
        }).when(session).sendMessage(any(TextMessage.class));
        SessionSink sink = new SessionSink(session, 64, 500);

        sink.offer(slot("world", "{\"a\":1}"));
        sink.offer(slot("world", "{\"a\":2}"));

        SessionSink.DrainResult result = sink.drainBatch(32, false);

        assertEquals(2, sent.size());
        assertEquals(0, result.mergedFrames());
        assertEquals("{\"a\":1}", sent.get(0));
        assertEquals("{\"a\":2}", sent.get(1));
    }

    /** 未声明 batch=1 的连接（老客户端）永远逐条，收不到它不认识的帧型 */
    @Test
    void 老连接逐条发送() throws Exception {
        WebSocketSession session = session("s1");
        List<String> sent = new ArrayList<>();
        doAnswer(inv -> {
            sent.add(((TextMessage) inv.getArgument(0)).getPayload());
            return null;
        }).when(session).sendMessage(any(TextMessage.class));
        SessionSink sink = new SessionSink(session, 64, 500);

        sink.offer(slot("world", "{\"a\":1}"));
        sink.offer(slot("world", "{\"a\":2}"));

        SessionSink.DrainResult result = sink.drainBatch(32, true);

        assertEquals(2, sent.size());
        assertEquals(0, result.mergedFrames());
        for (String frame : sent) {
            assertTrue(!frame.contains("frame_batch"), frame);
        }
    }

    /** 单次 drain 受 batchSize 限制，保证连接之间的公平性；剩余的下一轮写出 */
    @Test
    void 单次drain受batchSize限制() throws Exception {
        WebSocketSession session = batchSession("s1");
        List<String> sent = new ArrayList<>();
        doAnswer(inv -> {
            sent.add(((TextMessage) inv.getArgument(0)).getPayload());
            return null;
        }).when(session).sendMessage(any(TextMessage.class));
        SessionSink sink = new SessionSink(session, 64, 500);

        for (int i = 0; i < 10; i++) {
            sink.offer(slot("world", "{\"n\":" + i + "}"));
        }

        sink.drainBatch(4, true);

        assertEquals(1, sent.size(), "4 条合成一帧");
        assertTrue(sent.get(0).contains("\"count\":4"), sent.get(0));
        assertEquals(6, sink.drainBatch(32, true).mergedMessages(), "剩余 6 条随后一并写出");
    }

    /** 非 JSON 对象的 payload 退回逐条写，不产出非法的合批帧 */
    @Test
    void 非法payload退回逐条() throws Exception {
        WebSocketSession session = batchSession("s1");
        List<String> sent = new ArrayList<>();
        doAnswer(inv -> {
            sent.add(((TextMessage) inv.getArgument(0)).getPayload());
            return null;
        }).when(session).sendMessage(any(TextMessage.class));
        SessionSink sink = new SessionSink(session, 64, 500);

        sink.offer(slot("world", "not-json"));
        sink.offer(slot("world", "{\"a\":2}"));

        SessionSink.DrainResult result = sink.drainBatch(32, true);

        assertEquals(2, sent.size());
        assertEquals("not-json", sent.get(0));
        assertEquals("{\"a\":2}", sent.get(1));
        assertEquals(0, result.mergedFrames());
    }
}
