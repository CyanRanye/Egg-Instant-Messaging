package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.entity.Group;
import com.im.pivot.entity.User;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.mq.MqSendGate;
import com.im.pivot.repository.GroupMemberRepository;
import com.im.pivot.repository.GroupRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.GroupBotService;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.SensitiveWordService;
import com.im.pivot.fanout.WorldFanoutEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P0-4 回归：群聊发送者身份以会话为准，客户端伪造 senderId 不得进入 MQ。
 */
class GroupChatWebSocketHandlerSenderTest {

    private static final String USER = "alice";
    private static final long USER_ID = 7L;
    private static final long GROUP_ID = 1L;

    private final GroupRepository groupRepository = mock(GroupRepository.class);
    private final MqSendGate mqSendGate = mock(MqSendGate.class);
    private final SensitiveWordService sensitiveWordService = mock(SensitiveWordService.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final GroupMemberRepository groupMemberRepository = mock(GroupMemberRepository.class);
    private GroupChatWebSocketHandler handler;

    @BeforeEach
    void setUp() {
        // SessionRegistry.get() 依赖静态实例，测试里先初始化
        new SessionRegistry();
        handler = new GroupChatWebSocketHandler(
                groupRepository,
                mqSendGate,
                mock(IpRegionService.class),
                sensitiveWordService,
                mock(WorldFanoutEngine.class),
                mock(NicknameService.class),
                userRepository,
                groupMemberRepository,
                mock(GroupBotService.class));
        when(sensitiveWordService.filter(any())).thenAnswer(inv -> inv.getArgument(0));
        // 成员鉴权走 ql_members 主键点查
        when(groupMemberRepository.existsByGroupIdAndUsername(GROUP_ID, USER)).thenReturn(true);

        User user = new User();
        user.setId(USER_ID);
        user.setUsername(USER);
        when(userRepository.findByUsername(USER)).thenReturn(Optional.of(user));

        Group group = new Group();
        group.setId(GROUP_ID);
        group.setName("测试群");
        group.setOwner("bobby");
        group.setMembers("alice,bobby");
        group.setTotalMembers(2);
        when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
    }

    private WebSocketSession session() {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("s1");
        when(session.isOpen()).thenReturn(true);
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("username", USER);
        when(session.getAttributes()).thenReturn(attributes);
        return session;
    }

    /** 客户端伪造 senderId：拒绝且不进入 MQ（因此不会落库、不会扩散） */
    @Test
    void spoofedSenderIdIsRejectedAndNeverReachesMq() throws Exception {
        WebSocketSession session = session();
        handler.afterConnectionEstablished(session);
        handler.handleTextMessage(session, new TextMessage(
                "{\"type\":\"join\",\"groupId\":" + GROUP_ID + "}"));
        handler.handleTextMessage(session, new TextMessage(
                "{\"type\":\"message\",\"content\":\"hi\",\"senderId\":99}"));

        verify(mqSendGate, never()).sendAsync(any(), anyString(), any(), any());

        ArgumentCaptor<TextMessage> sent = ArgumentCaptor.forClass(TextMessage.class);
        verify(session, times(2)).sendMessage(sent.capture());
        String errorFrame = sent.getAllValues().get(1).getPayload();
        assertTrue(errorFrame.contains("BAD_REQUEST"), errorFrame);
    }

    /** 不带 senderId 的消息同样以会话 userId 落库；sender 字段只取会话用户名 */
    @Test
    void senderIdentityComesFromSessionAttributes() throws Exception {
        WebSocketSession session = session();
        handler.afterConnectionEstablished(session);
        handler.handleTextMessage(session, new TextMessage(
                "{\"type\":\"join\",\"groupId\":" + GROUP_ID + "}"));
        handler.handleTextMessage(session, new TextMessage(
                "{\"type\":\"message\",\"content\":\"hi\"}"));

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(mqSendGate, times(1)).sendAsync(any(), anyString(), body.capture(), any());

        Map<String, Object> mq = new ObjectMapper().readValue(body.getValue(), Map.class);
        assertEquals(USER_ID, ((Number) mq.get("senderId")).longValue());
        assertEquals(USER, mq.get("sender"));
    }

    /** 与会话一致的 senderId 保持兼容，不因校验被误拒 */
    @Test
    void matchingSenderIdStillAccepted() throws Exception {
        WebSocketSession session = session();
        handler.afterConnectionEstablished(session);
        handler.handleTextMessage(session, new TextMessage(
                "{\"type\":\"join\",\"groupId\":" + GROUP_ID + "}"));
        handler.handleTextMessage(session, new TextMessage(
                "{\"type\":\"message\",\"content\":\"hi\",\"senderId\":" + USER_ID + "}"));

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(mqSendGate, times(1)).sendAsync(any(), anyString(), body.capture(), any());

        Map<String, Object> mq = new ObjectMapper().readValue(body.getValue(), Map.class);
        assertEquals(USER_ID, ((Number) mq.get("senderId")).longValue());
    }
}
