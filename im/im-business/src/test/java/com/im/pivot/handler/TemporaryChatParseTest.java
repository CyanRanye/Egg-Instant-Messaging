package com.im.pivot.handler;

import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.SensitiveWordService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 临时聊天消息解析：四种消息类型都只解析一次 JSON 树，
 * 行为（错误分支与提示语）保持原样；非法 JSON 仍回错误帧。
 */
class TemporaryChatParseTest {

    private WorldFanoutEngine fanout;
    private TemporaryChatHandler handler;
    private WebSocketSession session;

    @BeforeEach
    void setUp() {
        fanout = mock(WorldFanoutEngine.class);
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        org.springframework.data.redis.core.HashOperations<String, Object, Object> hashOps =
                mock(org.springframework.data.redis.core.HashOperations.class);
        when(redisTemplate.opsForHash()).thenReturn(hashOps);
        handler = new TemporaryChatHandler(
                mock(RedisMessagePublisher.class),
                mock(RedisMessageSubscriber.class),
                mock(SensitiveWordService.class),
                fanout,
                redisTemplate,
                mock(com.im.pivot.service.NicknameService.class),
                mock(com.im.pivot.client.SfuInternalClient.class));
        session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("s1");
        // 实名化：身份取 JWT 握手属性
        when(session.getAttributes()).thenReturn(java.util.Map.of("username", "alice"));
    }

    @Test
    void CREATE_ROOM解析并进入建房分支() throws Exception {
        assertEquals("{\"type\":\"ERROR\",\"message\":\"房间已存在\"}",
                errorPayload("{\"type\":\"CREATE_ROOM\",\"roomName\":\"r1\",\"username\":\"alice\"}"));
    }

    @Test
    void JOIN_ROOM解析并进入进房分支() throws Exception {
        assertEquals("{\"type\":\"ERROR\",\"message\":\"房间不存在\"}",
                errorPayload("{\"type\":\"JOIN_ROOM\",\"roomName\":\"r1\",\"username\":\"alice\"}"));
    }

    @Test
    void SEND_MESSAGE解析并提示不在房间() throws Exception {
        assertEquals("{\"type\":\"ERROR\",\"message\":\"你不在任何房间中\"}",
                errorPayload("{\"type\":\"SEND_MESSAGE\",\"content\":\"hi\"}"));
    }

    @Test
    void 非法JSON仍返回错误帧() throws Exception {
        String payload = errorPayload("not-json");
        assertNotNull(payload);
        assertTrue(payload.contains("\"message\""), "错误帧应携带 message 字段");
    }

    private String errorPayload(String json) throws Exception {
        handler.handleTextMessage(session, new TextMessage(json));
        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(fanout, atLeastOnce()).sendTo(eq(session), captor.capture());
        return captor.getValue().getPayload();
    }
}
