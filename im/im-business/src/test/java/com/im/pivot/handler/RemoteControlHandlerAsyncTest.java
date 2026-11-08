package com.im.pivot.handler;

import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.model.CrossNodeMessage;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.RtcConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P1-2 回归：跨节点订阅回调只入队（fanoutEngine.sendTo），不直接写 socket；
 * 三处跨节点发布统一走异步方法，避免阻塞 WS / 订阅线程。
 */
class RemoteControlHandlerAsyncTest {

    private final RedisMessagePublisher publisher = mock(RedisMessagePublisher.class);
    private final RedisMessageSubscriber subscriber = mock(RedisMessageSubscriber.class);
    private final RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
    private final WorldFanoutEngine fanoutEngine = mock(WorldFanoutEngine.class);
    private RemoteControlHandler handler;

    @BeforeEach
    void setUp() throws Exception {
        new SessionRegistry();
        clearStaticMap("userSessions");
        clearStaticMap("controlPairs");
        clearStaticMap("controllerToTarget");
        clearStaticMap("targetToController");
        clearStaticMap("localSessions");
        handler = new RemoteControlHandler(
                publisher,
                subscriber,
                redisTemplate,
                mock(NicknameService.class),
                mock(RtcConfigService.class),
                fanoutEngine);
        handler.registerCrossNodeHandler();
    }

    @SuppressWarnings("unchecked")
    private static void clearStaticMap(String name) throws Exception {
        Field field = RemoteControlHandler.class.getDeclaredField(name);
        field.setAccessible(true);
        Map<String, Object> map = (Map<String, Object>) field.get(null);
        map.clear();
    }

    @SuppressWarnings("unchecked")
    private static <T> Map<String, T> staticMap(String name) throws Exception {
        Field field = RemoteControlHandler.class.getDeclaredField(name);
        field.setAccessible(true);
        return (Map<String, T>) field.get(null);
    }

    private WebSocketSession session(String id, String username) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        when(session.isOpen()).thenReturn(true);
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("username", username);
        when(session.getAttributes()).thenReturn(attributes);
        return session;
    }

    /** 订阅回调只调用 fanoutEngine.sendTo，绝不直接调用 session.sendMessage */
    @SuppressWarnings("unchecked")
    @Test
    void crossNodeCallbackEnqueuesInsteadOfWritingSocket() throws Exception {
        WebSocketSession bob = session("s-b", "bob");
        handler.afterConnectionEstablished(bob);

        ArgumentCaptor<BiConsumer<CrossNodeMessage, String>> captor =
                ArgumentCaptor.forClass(BiConsumer.class);
        verify(subscriber).registerHandler(eq("remote_control"), captor.capture());
        captor.getValue().accept(new CrossNodeMessage(
                "node-1", "remote_control", "bob", null, "{\"type\":\"control_end\"}"), null);

        verify(fanoutEngine).sendTo(eq(bob), any(TextMessage.class));
        verify(bob, never()).sendMessage(any());
    }

    /** WebRTC 信令转发：本地入队 + 跨节点异步发布，不再同步 publish */
    @Test
    void forwardMessagePublishesAsynchronously() throws Exception {
        WebSocketSession alice = session("s-a", "alice");
        handler.afterConnectionEstablished(alice);

        handler.handleTextMessage(alice, new TextMessage(
                "{\"type\":\"offer\",\"target\":\"bob\",\"sdp\":\"v=0\"}"));

        verify(publisher).publishToUserAsync(eq("remote_control"), eq("bob"), anyString());
        verify(publisher, never()).publishToUser(anyString(), anyString(), anyString());
    }

    /** 控制结束通知：走 sendMessage 的本地入队 + 异步发布 */
    @Test
    void controlEndPublishesAsynchronously() throws Exception {
        WebSocketSession alice = session("s-a", "alice");
        handler.afterConnectionEstablished(alice);
        staticMap("controllerToTarget").put("alice", "bob");

        handler.handleTextMessage(alice, new TextMessage("{\"type\":\"control_end\"}"));

        verify(publisher).publishToUserAsync(eq("remote_control"), eq("bob"), anyString());
        verify(publisher, never()).publishToUser(anyString(), anyString(), anyString());
    }

    /** 键鼠输入回执：校验通过后同样异步发布 */
    @Test
    void controlInputPublishesAsynchronously() throws Exception {
        WebSocketSession alice = session("s-a", "alice");
        handler.afterConnectionEstablished(alice);
        staticMap("controllerToTarget").put("alice", "bob");
        staticMap("targetToController").put("bob", "alice");
        staticMap("localSessions").put("sid-1", "alice|bob");

        handler.handleTextMessage(alice, new TextMessage(
                "{\"type\":\"control_input\",\"target\":\"bob\",\"sessionId\":\"sid-1\","
                        + "\"input\":{\"type\":\"mousemove\",\"x\":10,\"y\":20}}"));

        verify(publisher).publishToUserAsync(eq("remote_control"), eq("bob"), anyString());
        verify(publisher, never()).publishToUser(anyString(), anyString(), anyString());
    }

    /** 即使用户名对不上，本地连接也不会被直接写 socket */
    @Test
    void unknownTargetDoesNotWriteAnySocket() throws Exception {
        WebSocketSession alice = session("s-a", "alice");
        handler.afterConnectionEstablished(alice);

        handler.handleTextMessage(alice, new TextMessage(
                "{\"type\":\"offer\",\"target\":\"nobody\",\"sdp\":\"v=0\"}"));

        verify(fanoutEngine, never()).sendTo(any(), any());
        assertEquals(1, staticMap("userSessions").size());
    }
}
