package com.im.pivot.handler;

import com.im.pivot.config.SnowflakeIdGenerator;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.repository.PrivateMessageRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.ContactRelationCache;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.PendingRecallService;
import com.im.pivot.service.PrivateChatDeliveryPublisher;
import com.im.pivot.service.PrivateMessageService;
import com.im.pivot.service.SensitiveWordService;
import com.im.pivot.service.UnreadCountService;
import com.im.pivot.service.UserNodeRegistry;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 私聊多连接投递回归测试：
 * 同一用户同时存在私聊页面和消息弹窗两条 WS 时，两条都必须收到消息，
 * 否则会出现“聊天页不再收消息、弹窗还在弹”的现象。
 */
class PrivateChatHandlerTest {

    private static final String USER = "alice";

    private final UserNodeRegistry nodeRegistry = mock(UserNodeRegistry.class);
    private PrivateChatHandler handler;

    @BeforeEach
    void setUp() {
        // SessionRegistry.get() 依赖静态实例，测试里先初始化
        new SessionRegistry();
        handler = new PrivateChatHandler(
                mock(PrivateMessageRepository.class),
                mock(UserRepository.class),
                mock(PrivateMessageService.class),
                mock(ContactRelationCache.class),
                mock(UnreadCountService.class),
                mock(SnowflakeIdGenerator.class),
                nodeRegistry,
                mock(PrivateChatPersistenceConsumer.class),
                mock(PrivateChatDeliveryPublisher.class),
                mock(PendingRecallService.class),
                mock(RocketMQTemplate.class),
                mock(IpRegionService.class),
                mock(SensitiveWordService.class));
    }

    private WebSocketSession session(String id) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        when(session.isOpen()).thenReturn(true);
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("username", USER);
        when(session.getAttributes()).thenReturn(attributes);
        return session;
    }

    @Test
    void deliverBatchToLocal_sendsToEverySessionOfSameUser() throws Exception {
        WebSocketSession page = session("page");
        WebSocketSession popup = session("popup");
        handler.afterConnectionEstablished(page);
        handler.afterConnectionEstablished(popup);

        handler.deliverBatchToLocal(USER, List.of("{\"type\":\"message\"}"), null);

        verify(page).sendMessage(any(TextMessage.class));
        verify(popup).sendMessage(any(TextMessage.class));
    }

    @Test
    void closingOneSession_keepsRouteAndOtherSessionAlive() throws Exception {
        WebSocketSession page = session("page");
        WebSocketSession popup = session("popup");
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
}
