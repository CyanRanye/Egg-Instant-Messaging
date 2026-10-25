package com.im.pivot.fanout;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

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
}
