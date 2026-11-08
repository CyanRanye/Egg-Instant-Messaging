package com.im.pivot.handler;

import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.SensitiveWordService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P1-1 回归：临时聊天点对点投递走 username 索引，不再遍历全部会话。
 */
class TemporaryChatUserIndexTest {

    private final RedisMessagePublisher publisher = mock(RedisMessagePublisher.class);
    private final RedisMessageSubscriber subscriber = mock(RedisMessageSubscriber.class);
    private final SensitiveWordService sensitiveWordService = mock(SensitiveWordService.class);
    private final WorldFanoutEngine fanoutEngine = mock(WorldFanoutEngine.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final SetOperations<String, String> setOps = mock(SetOperations.class);

    private TemporaryChatHandler handler;

    @BeforeEach
    void setUp() {
        new SessionRegistry();
        when(redis.opsForSet()).thenReturn(setOps);
        when(setOps.members(anyString())).thenReturn(new HashSet<>());
        handler = new TemporaryChatHandler(publisher, subscriber, sensitiveWordService, fanoutEngine, redis);
    }

    private WebSocketSession session(String id, boolean open) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        when(session.isOpen()).thenReturn(open);
        return session;
    }

    @SuppressWarnings("unchecked")
    private <T> T field(String name) throws Exception {
        Field field = TemporaryChatHandler.class.getDeclaredField(name);
        field.setAccessible(true);
        return (T) field.get(handler);
    }

    /** 本地命中：O(1) 直取索引，10 万条会话映射不参与查找 */
    @Test
    void sendToUserHitsIndexWithoutScanningAllSessions() throws Exception {
        WebSocketSession target = session("s-target", true);
        Map<String, WebSocketSession> index = field("userSessions");
        Map<String, String> sessionToUsername = field("sessionToUsernameMap");
        index.put("bob", target);
        for (int i = 0; i < 100_000; i++) {
            sessionToUsername.put("s-" + i, "user-" + i);
        }

        handler.sendToUser("bob", Map.of("type", "VOICE_OFFER"));

        verify(fanoutEngine).sendTo(eq(target), any(TextMessage.class));
        verify(publisher, never()).publishToUser(anyString(), anyString(), anyString());
    }

    /** 本地未命中：仍保留 Redis 转发兜底（目标可能在其他节点） */
    @Test
    void sendToUserFallsBackToRedisWhenTargetNotLocal() throws Exception {
        handler.sendToUser("bob", Map.of("type", "VOICE_OFFER"));

        verify(publisher).publishToUser(eq("temporary_chat"), eq("bob"), anyString());
        verify(fanoutEngine, never()).sendTo(any(), any());
    }

    /** 退房：索引条目被清除，且与 sessions 数量一致 */
    @Test
    void leaveRoomRemovesIndexEntry() throws Exception {
        WebSocketSession session = session("s1", true);
        Map<String, WebSocketSession> index = field("userSessions");
        Map<String, WebSocketSession> sessions = field("sessions");
        Map<String, String> rooms = field("sessionToRoomMap");
        Map<String, String> usernames = field("sessionToUsernameMap");
        sessions.put("s1", session);
        rooms.put("s1", "r1");
        usernames.put("s1", "bob");
        index.put("bob", session);

        handler.handleTextMessage(session, new TextMessage("{\"type\":\"LEAVE_ROOM\"}"));

        assertFalse(index.containsKey("bob"));
        assertEquals(0, sessions.size());
    }

    /** 改名：旧用户名索引移除，新用户名指向同一连接 */
    @Test
    void changeUsernameMovesIndexEntry() throws Exception {
        WebSocketSession session = session("s1", true);
        Map<String, WebSocketSession> index = field("userSessions");
        Map<String, String> rooms = field("sessionToRoomMap");
        Map<String, String> usernames = field("sessionToUsernameMap");
        rooms.put("s1", "r1");
        usernames.put("s1", "bob");
        index.put("bob", session);
        when(setOps.isMember(eq("lts:members:r1"), eq("alice"))).thenReturn(Boolean.FALSE);

        handler.handleTextMessage(session, new TextMessage(
                "{\"type\":\"CHANGE_USERNAME\",\"newUsername\":\"alice\"}"));

        assertFalse(index.containsKey("bob"));
        assertEquals(session, index.get("alice"));
        assertEquals("alice", usernames.get("s1"));
    }

    /** 断线：索引无残留 */
    @Test
    void closeRemovesIndexEntry() throws Exception {
        WebSocketSession session = session("s1", true);
        Map<String, WebSocketSession> index = field("userSessions");
        Map<String, WebSocketSession> sessions = field("sessions");
        Map<String, String> rooms = field("sessionToRoomMap");
        Map<String, String> usernames = field("sessionToUsernameMap");
        sessions.put("s1", session);
        rooms.put("s1", "r1");
        usernames.put("s1", "bob");
        index.put("bob", session);

        handler.afterConnectionClosed(session, null);

        assertNull(index.get("bob"));
        assertEquals(0, sessions.size());
        assertNull(rooms.get("s1"));
        assertNull(usernames.get("s1"));
    }
}
