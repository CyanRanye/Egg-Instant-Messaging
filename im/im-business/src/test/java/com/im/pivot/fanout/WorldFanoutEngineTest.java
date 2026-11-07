package com.im.pivot.fanout;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * WorldFanoutEngine 单元测试：验证注册/注销、广播投递、历史消息单独投递。
 */
class WorldFanoutEngineTest {

    private WorldFanoutEngine engine;

    private WebSocketSession session(String id) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        return session;
    }

    private WorldFanoutEngine engine() {
        engine = new WorldFanoutEngine(8, 100, 4, 8, 4);
        return engine;
    }

    @AfterEach
    void tearDown() {
        if (engine != null) {
            engine.shutdown();
            engine = null;
        }
    }

    @Test
    void broadcastsToAllRegisteredSessions() throws Exception {
        WorldFanoutEngine engine = engine();
        WebSocketSession s1 = session("s1");
        WebSocketSession s2 = session("s2");
        engine.register(s1);
        engine.register(s2);

        engine.broadcast("hello");

        verify(s1, timeout(2000)).sendMessage(any(TextMessage.class));
        verify(s2, timeout(2000)).sendMessage(any(TextMessage.class));
        assertEquals(2, engine.size());
    }

    @Test
    void unregisterStopsDelivery() throws Exception {
        WorldFanoutEngine engine = engine();
        WebSocketSession s1 = session("s1");
        engine.register(s1);

        engine.broadcast("one");
        verify(s1, timeout(2000)).sendMessage(any(TextMessage.class));

        engine.unregister("s1");
        engine.broadcast("two");
        verify(s1, after(300).times(1)).sendMessage(any(TextMessage.class));
        assertEquals(0, engine.size());
    }

    @Test
    void sendToDeliversHistoryToSingleSession() throws Exception {
        WorldFanoutEngine engine = engine();
        WebSocketSession s1 = session("s1");
        WebSocketSession s2 = session("s2");
        engine.register(s1);
        engine.register(s2);

        engine.sendTo(s1, new TextMessage("history"));

        verify(s1, timeout(2000)).sendMessage(any(TextMessage.class));
        verify(s2, after(300).times(0)).sendMessage(any(TextMessage.class));
    }

    @Test
    void slowSessionDoesNotBlockFastSession() throws Exception {
        WorldFanoutEngine engine = engine();
        CountDownLatch slowEntered = new CountDownLatch(1);
        CountDownLatch releaseSlow = new CountDownLatch(1);

        WebSocketSession slow = session("slow");
        WebSocketSession fast = session("fast");
        doAnswer(invocation -> {
            slowEntered.countDown();
            releaseSlow.await(10, TimeUnit.SECONDS);
            return null;
        }).when(slow).sendMessage(any(TextMessage.class));

        engine.register(slow);
        engine.register(fast);

        engine.broadcast("hello");

        try {
            // 慢客户端已进入阻塞发送，快客户端仍应能收到消息
            assertTrue(slowEntered.await(3, TimeUnit.SECONDS), "慢客户端应已开始发送");
            verify(fast, timeout(2000)).sendMessage(any(TextMessage.class));
        } finally {
            releaseSlow.countDown();
        }
    }

    @Test
    void sizeReflectsRegisterAndUnregister() {
        WorldFanoutEngine engine = engine();
        WebSocketSession s1 = session("s1");
        assertEquals(0, engine.size());
        engine.register(s1);
        assertEquals(1, engine.size());
        engine.unregister("s1");
        assertEquals(0, engine.size());
    }

    @Test
    void broadcastDoesNotLeakAcrossChannels() throws Exception {
        WorldFanoutEngine engine = engine();
        WebSocketSession s1 = session("s1");
        WebSocketSession s2 = session("s2");
        engine.register(s1, "group:1");
        engine.register(s2, "group:2");

        engine.broadcast("group:1", "hello");

        verify(s1, timeout(2000)).sendMessage(any(TextMessage.class));
        verify(s2, after(300).times(0)).sendMessage(any(TextMessage.class));
        assertEquals(1, engine.channelSize("group:1"));
        assertEquals(1, engine.channelSize("group:2"));
    }

    @Test
    void broadcastExceptSkipsExcludedSession() throws Exception {
        WorldFanoutEngine engine = engine();
        WebSocketSession s1 = session("s1");
        WebSocketSession s2 = session("s2");
        engine.register(s1, "live:r1");
        engine.register(s2, "live:r1");

        engine.broadcastExcept("live:r1", "hello", "s1");

        verify(s2, timeout(2000)).sendMessage(any(TextMessage.class));
        verify(s1, after(300).times(0)).sendMessage(any(TextMessage.class));
    }

    @Test
    void sessionCanSubscribeToMultipleChannels() throws Exception {
        WorldFanoutEngine engine = engine();
        WebSocketSession s1 = session("s1");
        engine.register(s1, "lts:lobby");
        engine.register(s1, "lts:room:r1");

        engine.broadcast("lts:lobby", "lobby");
        engine.broadcast("lts:room:r1", "room");

        verify(s1, timeout(2000).times(2)).sendMessage(any(TextMessage.class));
    }

    @Test
    void unregisterOneChannelKeepsOther() throws Exception {
        WorldFanoutEngine engine = engine();
        WebSocketSession s1 = session("s1");
        engine.register(s1, "lts:lobby");
        engine.register(s1, "lts:room:r1");

        engine.unregister("s1", "lts:room:r1");

        engine.broadcast("lts:room:r1", "room");
        verify(s1, after(300).times(0)).sendMessage(any(TextMessage.class));

        engine.broadcast("lts:lobby", "lobby");
        verify(s1, timeout(2000)).sendMessage(any(TextMessage.class));

        assertEquals(0, engine.channelSize("lts:room:r1"));
        assertEquals(1, engine.channelSize("lts:lobby"));
    }

    @Test
    void broadcastBatchDeliversAllMessagesInOrder() throws Exception {
        WorldFanoutEngine engine = engine();
        WebSocketSession s1 = session("s1");
        engine.register(s1, "group:7");

        engine.broadcastBatch("group:7", List.of("m1", "m2", "m3"));

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(s1, timeout(2000).times(3)).sendMessage(captor.capture());
        assertEquals(List.of("m1", "m2", "m3"),
                captor.getAllValues().stream().map(TextMessage::getPayload).toList());
    }

    @Test
    void broadcastBatchKeepsChannelsIsolated() throws Exception {
        WorldFanoutEngine engine = engine();
        WebSocketSession s1 = session("s1");
        WebSocketSession s2 = session("s2");
        engine.register(s1, "group:7");
        engine.register(s2, "group:9");

        engine.broadcastBatch("group:7", List.of("a", "b"));
        engine.broadcastBatch("group:9", List.of("c"));

        ArgumentCaptor<TextMessage> s1Captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(s1, timeout(2000).times(2)).sendMessage(s1Captor.capture());
        assertEquals(List.of("a", "b"), s1Captor.getAllValues().stream().map(TextMessage::getPayload).toList());
        verify(s2, timeout(2000).times(1)).sendMessage(any(TextMessage.class));
    }

    @Test
    void broadcastBatchToUnknownChannelIsNoop() throws Exception {
        WorldFanoutEngine engine = engine();
        WebSocketSession s1 = session("s1");
        engine.register(s1, "group:7");

        engine.broadcastBatch("group:404", List.of("x"));

        verify(s1, after(300).times(0)).sendMessage(any(TextMessage.class));
    }

    @Test
    void statsExposeChannelsAndDeliveredFrames() throws Exception {
        WorldFanoutEngine engine = engine();
        WebSocketSession s1 = session("s1");
        engine.register(s1, "group:7");
        engine.register(s1, "world");

        engine.broadcastBatch("group:7", List.of("a", "b"));

        verify(s1, timeout(2000).times(2)).sendMessage(any(TextMessage.class));

        @SuppressWarnings("unchecked")
        Map<String, Integer> channels = (Map<String, Integer>) engine.stats().get("channels");
        assertEquals(1, channels.get("group:7"));
        assertEquals(1, channels.get("world"));
        assertEquals(1, engine.stats().get("sinks"));
        assertTrue((Long) engine.stats().get("deliveredFrames") >= 2);
    }

    // ==================== 帧合批 ====================

    /** 声明支持合批的连接：构造一个带 frameBatch 属性的会话 */
    private WebSocketSession batchSession(String id, boolean batch) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        when(session.isOpen()).thenReturn(true);
        java.util.Map<String, Object> attrs = new java.util.HashMap<>();
        attrs.put("frameBatch", batch);
        when(session.getAttributes()).thenReturn(attrs);
        return session;
    }

    /** 整频道都支持合批时，一窗 N 条消息只下发 1 帧 */
    @Test
    void 合批连接收到一帧而不是N帧() throws Exception {
        engine = new WorldFanoutEngine(64, 500, 2, 32, 1);
        java.util.List<String> sent = new java.util.concurrent.CopyOnWriteArrayList<>();
        WebSocketSession s1 = batchSession("b1", true);
        doAnswer(inv -> {
            sent.add(((TextMessage) inv.getArgument(0)).getPayload());
            return null;
        }).when(s1).sendMessage(any(TextMessage.class));

        engine.register(s1, "group:1");
        engine.broadcastBatch("group:1", List.of("{\"a\":1}", "{\"a\":2}", "{\"a\":3}"));

        verify(s1, timeout(2000).times(1)).sendMessage(any(TextMessage.class));
        assertEquals(1, sent.size(), "三条消息应合成一帧");
        String frame = sent.get(0);
        assertTrue(frame.contains("\"type\":\"frame_batch\""), frame);
        assertTrue(frame.contains("\"count\":3"), frame);
        assertTrue(frame.contains("{\"a\":1}") && frame.contains("{\"a\":2}") && frame.contains("{\"a\":3}"), frame);
        assertEquals(1L, engine.stats().get("batchedFrames"));
        assertEquals(3L, engine.stats().get("batchedMessages"));
    }

    /**
     * 群聊在频道里有老连接时入口合批跳过，且出队合并不作用于群聊：
     * 所有连接都逐条收，绝不把 frame_batch 发给不支持它的客户端。
     */
    @Test
    void 群聊存在老连接时全部逐条发送() throws Exception {
        engine = new WorldFanoutEngine(64, 500, 2, 32, 1);
        WebSocketSession modern = batchSession("m1", true);
        WebSocketSession legacy = session("l1");
        when(legacy.isOpen()).thenReturn(true);

        engine.register(modern, "group:2");
        engine.register(legacy, "group:2");
        engine.broadcastBatch("group:2", List.of("{\"b\":1}", "{\"b\":2}"));

        verify(modern, timeout(2000).times(2)).sendMessage(any(TextMessage.class));
        verify(legacy, timeout(2000).times(2)).sendMessage(any(TextMessage.class));
        assertEquals(0L, engine.stats().get("batchedFrames"));
        assertEquals(0L, engine.stats().get("drainBatchedFrames"));
        assertEquals(1L, engine.stats().get("batchFallbacks"));
    }

    /**
     * 世界频道靠出队合并：入口被老连接挡住时，支持合批的连接在出队侧仍把自己
     * 队列里的同频道消息合成一帧，老连接照旧逐条——合并决策是<b>按连接</b>的。
     *
     * <p>用 broadcastBatch 一次性入队是为了让三条消息确定性地相邻；生产上世界频道
     * 走逐条 broadcast，靠突发时消息自然相邻来合并，低速率下不合并。</p>
     */
    @Test
    void 世界频道出队时按连接合并() throws Exception {
        engine = new WorldFanoutEngine(64, 500, 2, 32, 1);
        java.util.List<String> modernSent = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.List<String> legacySent = new java.util.concurrent.CopyOnWriteArrayList<>();
        WebSocketSession modern = batchSession("w1", true);
        WebSocketSession legacy = session("l1");
        when(legacy.isOpen()).thenReturn(true);
        doAnswer(inv -> {
            modernSent.add(((TextMessage) inv.getArgument(0)).getPayload());
            return null;
        }).when(modern).sendMessage(any(TextMessage.class));
        doAnswer(inv -> {
            legacySent.add(((TextMessage) inv.getArgument(0)).getPayload());
            return null;
        }).when(legacy).sendMessage(any(TextMessage.class));

        engine.register(modern, "world");
        engine.register(legacy, "world");
        engine.broadcastBatch(WorldFanoutEngine.WORLD_CHANNEL,
                List.of("{\"a\":1}", "{\"a\":2}", "{\"a\":3}"));

        // 新连接：出队合并，一帧装三条
        verify(modern, timeout(2000).times(1)).sendMessage(any(TextMessage.class));
        assertEquals(1, modernSent.size());
        assertTrue(modernSent.get(0).contains("\"count\":3"), modernSent.get(0));
        // 老连接：逐条，绝不收到它不认识的 frame_batch
        verify(legacy, timeout(2000).times(3)).sendMessage(any(TextMessage.class));
        assertEquals("{\"a\":1}", legacySent.get(0));
        assertEquals("{\"a\":3}", legacySent.get(2));
        assertEquals(1L, engine.stats().get("batchedFrames"));
        assertEquals(3L, engine.stats().get("batchedMessages"));
        assertEquals(0L, engine.stats().get("entryBatchedFrames"));
        assertEquals(1L, engine.stats().get("drainBatchedFrames"));
        assertEquals(1L, engine.stats().get("batchFallbacks"));
    }

    /** 单条消息不套合批外壳，省掉一次多余的包装 */
    @Test
    void 单条消息保持原帧格式() throws Exception {
        engine = new WorldFanoutEngine(64, 500, 2, 32, 1);
        java.util.List<String> sent = new java.util.concurrent.CopyOnWriteArrayList<>();
        WebSocketSession s1 = batchSession("c1", true);
        doAnswer(inv -> {
            sent.add(((TextMessage) inv.getArgument(0)).getPayload());
            return null;
        }).when(s1).sendMessage(any(TextMessage.class));

        engine.register(s1, "group:3");
        engine.broadcastBatch("group:3", List.of("{\"c\":1}"));

        verify(s1, timeout(2000).times(1)).sendMessage(any(TextMessage.class));
        assertEquals("{\"c\":1}", sent.get(0), "单条消息必须原样下发");
    }

    /** 老连接退出后，频道重新允许合批 */
    @Test
    void 老连接退出后恢复合批() throws Exception {
        engine = new WorldFanoutEngine(64, 500, 2, 32, 1);
        java.util.List<String> sent = new java.util.concurrent.CopyOnWriteArrayList<>();
        WebSocketSession modern = batchSession("m2", true);
        WebSocketSession legacy = session("l2");
        when(legacy.isOpen()).thenReturn(true);
        doAnswer(inv -> {
            sent.add(((TextMessage) inv.getArgument(0)).getPayload());
            return null;
        }).when(modern).sendMessage(any(TextMessage.class));

        engine.register(modern, "group:4");
        engine.register(legacy, "group:4");
        engine.unregister("l2");
        engine.broadcastBatch("group:4", List.of("{\"d\":1}", "{\"d\":2}"));

        verify(modern, timeout(2000).times(1)).sendMessage(any(TextMessage.class));
        assertEquals(1, sent.size());
        assertTrue(sent.get(0).contains("frame_batch"), sent.get(0));
    }
}