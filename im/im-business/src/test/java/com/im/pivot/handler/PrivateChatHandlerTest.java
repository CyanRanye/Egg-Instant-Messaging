package com.im.pivot.handler;

import com.im.pivot.config.SnowflakeIdGenerator;
import com.im.pivot.entity.User;
import com.im.pivot.fanout.WorldFanoutEngine;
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
import org.junit.jupiter.api.AfterEach;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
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
    private WorldFanoutEngine fanoutEngine;
    private PrivateChatHandler handler;

    @BeforeEach
    void setUp() {
        // SessionRegistry.get() 依赖静态实例，测试里先初始化
        new SessionRegistry();
        // 真实扇出引擎：投递已改为异步入队，验证发送需要等待 worker 写出
        fanoutEngine = new WorldFanoutEngine(64, 500, 4, 4);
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
                fanoutEngine);
    }

    @AfterEach
    void tearDown() {
        fanoutEngine.shutdown();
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

        verify(page, timeout(1000)).sendMessage(any(TextMessage.class));
        verify(popup, timeout(1000)).sendMessage(any(TextMessage.class));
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
        verify(popup, timeout(1000)).sendMessage(any(TextMessage.class));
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

    private WebSocketSession batchSession(String id) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        when(session.isOpen()).thenReturn(true);
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("username", USER);
        attributes.put("userId", USER_ID);
        attributes.put("frameBatch", Boolean.TRUE);
        when(session.getAttributes()).thenReturn(attributes);
        return session;
    }

    /** 声明 batch=1 的连接：同一批多条消息合成一帧 frame_batch 下发 */
    @Test
    void deliverBatchToLocal_mergesIntoSingleFrameForBatchSession() throws Exception {
        WebSocketSession s = batchSession("b1");
        handler.afterConnectionEstablished(s);

        handler.deliverBatchToLocal(USER,
                List.of("{\"type\":\"message\",\"id\":1}", "{\"type\":\"message\",\"id\":2}", "{\"type\":\"message\",\"id\":3}"), null);

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(s, timeout(1000).times(1)).sendMessage(captor.capture());
        String frame = captor.getValue().getPayload();
        org.junit.jupiter.api.Assertions.assertTrue(frame.contains("\"type\":\"frame_batch\""), frame);
        org.junit.jupiter.api.Assertions.assertTrue(frame.contains("\"count\":3"), frame);
        org.junit.jupiter.api.Assertions.assertTrue(frame.contains("\"id\":1") && frame.contains("\"id\":3"), frame);
    }

    /** 未声明 batch=1 的连接（老客户端）：保持逐条下发，绝不收到它不认识的帧型 */
    @Test
    void deliverBatchToLocal_keepsPerPayloadFramesForLegacySession() throws Exception {
        WebSocketSession s = session();
        handler.afterConnectionEstablished(s);

        handler.deliverBatchToLocal(USER,
                List.of("{\"type\":\"message\",\"id\":1}", "{\"type\":\"message\",\"id\":2}"), null);

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(s, timeout(1000).times(2)).sendMessage(captor.capture());
        org.junit.jupiter.api.Assertions.assertEquals("{\"type\":\"message\",\"id\":1}",
                captor.getAllValues().get(0).getPayload());
        org.junit.jupiter.api.Assertions.assertEquals("{\"type\":\"message\",\"id\":2}",
                captor.getAllValues().get(1).getPayload());
    }

    private User user() {
        User user = new User();
        user.setId(USER_ID);
        user.setUsername(USER);
        return user;
    }

    private ThreadPoolExecutor unreadExecutor() throws Exception {
        java.lang.reflect.Field field = PrivateChatHandler.class.getDeclaredField("unreadInitExecutor");
        field.setAccessible(true);
        return (ThreadPoolExecutor) field.get(handler);
    }

    /** 等待异步未读初始化任务全部完成（按已完成任务总数判定，避免轮询竞态） */
    private void awaitUnreadInit(int expectedTotalTasks) throws Exception {
        ThreadPoolExecutor executor = unreadExecutor();
        long deadline = System.currentTimeMillis() + 3000;
        while (executor.getCompletedTaskCount() < expectedTotalTasks
                && System.currentTimeMillis() < deadline) {
            Thread.sleep(2);
        }
        assertTrue(executor.getCompletedTaskCount() >= expectedTotalTasks, "未读初始化任务未在超时内完成");
    }

    /** userId 走本地缓存：同一 username 连续两次建连只查一次库 */
    @Test
    void repeatedConnectsResolveUserIdOnce() throws Exception {
        when(userRepository.findByUsername(USER)).thenReturn(Optional.of(user()));

        handler.afterConnectionEstablished(session());
        handler.afterConnectionEstablished(anotherSession("popup"));
        awaitUnreadInit(2);

        verify(userRepository, times(1)).findByUsername(USER);
    }

    /** 未读总数异步推送：建连不阻塞，最终仍以 unread_count 帧送达 */
    @Test
    void unreadCountIsPushedAsynchronously() throws Exception {
        when(userRepository.findByUsername(USER)).thenReturn(Optional.of(user()));
        when(unreadCountService.rebuildTotal(USER_ID)).thenReturn(5L);
        WebSocketSession page = session();

        handler.afterConnectionEstablished(page);

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(page, timeout(2000)).sendMessage(captor.capture());
        assertTrue(captor.getValue().getPayload().contains("\"type\":\"unread_count\""));
        assertTrue(captor.getValue().getPayload().contains("\"count\":5"));
    }

    /** 任务执行前连接已关闭：不再发送未读帧 */
    @Test
    void unreadCountSkippedWhenSessionClosedBeforeTaskRuns() throws Exception {
        when(userRepository.findByUsername(USER)).thenReturn(Optional.of(user()));
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(unreadCountService.rebuildTotal(USER_ID)).thenAnswer(invocation -> {
            started.countDown();
            release.await(2, TimeUnit.SECONDS);
            return 5L;
        });
        WebSocketSession page = session();

        handler.afterConnectionEstablished(page);
        assertTrue(started.await(2, TimeUnit.SECONDS));
        when(page.isOpen()).thenReturn(false);
        release.countDown();
        awaitUnreadInit(1);

        verify(page, never()).sendMessage(any(TextMessage.class));
    }

    /** 执行器已关闭导致任务被拒绝时，建连本身不抛异常 */
    @Test
    void rejectedUnreadTaskDoesNotThrow() throws Exception {
        when(userRepository.findByUsername(USER)).thenReturn(Optional.of(user()));
        ThreadPoolExecutor executor = unreadExecutor();
        executor.shutdownNow();

        handler.afterConnectionEstablished(session());
    }
}
