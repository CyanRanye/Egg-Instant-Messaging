package com.im.pivot.handler;

import com.im.pivot.config.SnowflakeIdGenerator;
import com.im.pivot.entity.User;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.mq.MqSendGate;
import com.im.pivot.repository.PrivateMessageRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.ContactRelationCache;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.PendingRecallService;
import com.im.pivot.service.PrivateChatDeliveryPublisher;
import com.im.pivot.service.PrivateMessageService;
import com.im.pivot.service.SensitiveWordService;
import com.im.pivot.service.UnreadCountService;
import com.im.pivot.service.UserNodeRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 私聊多连接投递 + 撤回未读回滚回归测试。
 */
class PrivateChatHandlerTest {

    private static final String USER = "alice";
    private static final String PEER = "bob";
    private static final long USER_ID = 7L;
    private static final long PEER_ID = 9L;

    private final UserNodeRegistry nodeRegistry = mock(UserNodeRegistry.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final ContactRelationCache contactRelationCache = mock(ContactRelationCache.class);
    private final PrivateMessageService privateMessageService = mock(PrivateMessageService.class);
    private final UnreadCountService unreadCountService = mock(UnreadCountService.class);
    private final PrivateChatDeliveryPublisher deliveryPublisher = mock(PrivateChatDeliveryPublisher.class);
    private final com.im.pivot.service.PrivateAckMetrics ackMetrics =
            mock(com.im.pivot.service.PrivateAckMetrics.class);
    private PrivateChatHandler handler;

    @BeforeEach
    void setUp() {
        // SessionRegistry.get() 依赖静态实例，测试里先初始化
        new SessionRegistry();
        handler = new PrivateChatHandler(
                mock(PrivateMessageRepository.class),
                userRepository,
                privateMessageService,
                contactRelationCache,
                unreadCountService,
                mock(SnowflakeIdGenerator.class),
                nodeRegistry,
                mock(PrivateChatPersistenceConsumer.class),
                deliveryPublisher,
                mock(PendingRecallService.class),
                mock(MqSendGate.class),
                mock(IpRegionService.class),
                mock(SensitiveWordService.class),
                mock(NicknameService.class),
                ackMetrics);
    }

    private WebSocketSession session() {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("page");
        when(session.isOpen()).thenReturn(true);
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("username", USER);
        attributes.put("userId", USER_ID);
        when(session.getAttributes()).thenReturn(attributes);
        return session;
    }

    private WebSocketSession anotherSession(String id) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        when(session.isOpen()).thenReturn(true);
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("username", USER);
        attributes.put("userId", USER_ID);
        when(session.getAttributes()).thenReturn(attributes);
        return session;
    }

    @Test
    void deliverBatchToLocal_sendsToEverySessionOfSameUser() throws Exception {
        WebSocketSession page = session();
        WebSocketSession popup = anotherSession("popup");
        handler.afterConnectionEstablished(page);
        handler.afterConnectionEstablished(popup);

        handler.deliverBatchToLocal(USER, List.of("{\"type\":\"message\"}"), null);

        verify(page).sendMessage(any(TextMessage.class));
        verify(popup).sendMessage(any(TextMessage.class));
    }

    @Test
    void closingOneSession_keepsRouteAndOtherSessionAlive() throws Exception {
        WebSocketSession page = session();
        WebSocketSession popup = anotherSession("popup");
        handler.afterConnectionEstablished(page);
        handler.afterConnectionEstablished(popup);

        handler.afterConnectionClosed(page, CloseStatus.NORMAL);
        handler.deliverToLocal(USER, "{\"type\":\"message\"}", null);

        verify(page, never()).sendMessage(any(TextMessage.class));
        verify(popup).sendMessage(any(TextMessage.class));
        verify(nodeRegistry, never()).unregister(USER);

        handler.afterConnectionClosed(popup, CloseStatus.NORMAL);
        verify(nodeRegistry).unregister(USER);
    }

    /**
     * 撤回一条已落库的消息后，接收方该会话未读要 -1，
     * 否则对方徽标会一直挂着那个"1"。
     */
    @Test
    void recallDecrementsPeerUnread() throws Exception {
        when(contactRelationCache.isContact(USER, PEER)).thenReturn(true);
        when(privateMessageService.deleteMessageByIdAndSenderId(123L, USER_ID)).thenReturn(1);
        User peer = new User();
        peer.setId(PEER_ID);
        when(userRepository.findByUsername(PEER)).thenReturn(Optional.of(peer));

        WebSocketSession page = session();
        handler.afterConnectionEstablished(page);

        handler.handleTextMessage(page, new TextMessage(
                "{\"type\":\"recall\",\"messageId\":\"123\",\"receiver\":\"" + PEER + "\"}"));

        verify(unreadCountService).decrementByRecall(PEER_ID, USER_ID);
    }

    /**
     * 消息还没落库时撤回（deleted == 0）不应该扣未读：
     * 消费端遇到 pendingRecall 会跳过未读累加，两边必须一致。
     */
    @Test
    void recallBeforePersistDoesNotDecrementUnread() throws Exception {
        when(contactRelationCache.isContact(USER, PEER)).thenReturn(true);
        when(privateMessageService.deleteMessageByIdAndSenderId(123L, USER_ID)).thenReturn(0);

        WebSocketSession page = session();
        handler.afterConnectionEstablished(page);

        handler.handleTextMessage(page, new TextMessage(
                "{\"type\":\"recall\",\"messageId\":\"123\",\"receiver\":\"" + PEER + "\"}"));

        verify(unreadCountService, never()).decrementByRecall(any(), any());
    }

    /**
     * 前端显式结束「正在输入」时发 typing_end：路由必须与 typing 同级转发，
     * 否则对端只能等 3 秒超时，正在输入提示无法立刻消失。
     */
    @Test
    void typingEndIsForwardedToPeer() throws Exception {
        WebSocketSession page = session();
        handler.afterConnectionEstablished(page);

        handler.handleTextMessage(page, new TextMessage(
                "{\"type\":\"typing_end\",\"contact\":\"" + PEER + "\"}"));

        Map<String, Object> sent = captureTypingPayload();
        assertEquals("typing_end", sent.get("type"));
        assertEquals(USER, sent.get("sender"));
    }

    /** typing 行为保持不变 */
    @Test
    void typingIsForwardedAsTyping() throws Exception {
        WebSocketSession page = session();
        handler.afterConnectionEstablished(page);

        handler.handleTextMessage(page, new TextMessage(
                "{\"type\":\"typing\",\"contact\":\"" + PEER + "\"}"));

        Map<String, Object> sent = captureTypingPayload();
        assertEquals("typing", sent.get("type"));
        assertEquals(USER, sent.get("sender"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> captureTypingPayload() throws Exception {
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(deliveryPublisher).publish(eq(PEER), payload.capture(), isNull());
        return new ObjectMapper().readValue(payload.getValue(), Map.class);
    }
}
