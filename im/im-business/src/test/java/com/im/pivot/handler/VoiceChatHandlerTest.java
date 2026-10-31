package com.im.pivot.handler;

import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.UserNodeRegistry;
import com.im.pivot.service.VoiceCallRegistry;
import com.im.pivot.service.DndService;
import com.im.pivot.service.NicknameService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 通话占用（忙线）回归测试。
 *
 * <p>规则：通话一旦建立（含振铃中），双方都被占用，第三方打给任意一方都必须被服务端直接拒绝，
 * 且在拒绝路径上不能碰这通电话的状态（不能误 end、不能误通知通话双方）。</p>
 */
class VoiceChatHandlerTest {

    private final RedisMessagePublisher publisher = mock(RedisMessagePublisher.class);
    private final RedisMessageSubscriber subscriber = mock(RedisMessageSubscriber.class);
    private final UserNodeRegistry nodeRegistry = mock(UserNodeRegistry.class);
    private final VoiceCallRegistry callRegistry = mock(VoiceCallRegistry.class);
    private final DndService dndService = mock(DndService.class);

    private VoiceChatHandler handler;

    @BeforeEach
    void setUp() {
        // SessionRegistry.get() 依赖静态实例，测试里先初始化
        new SessionRegistry();
        when(dndService.isDnd(org.mockito.ArgumentMatchers.anyString())).thenReturn(false);
        handler = new VoiceChatHandler(publisher, subscriber, nodeRegistry, callRegistry, dndService,
                mock(NicknameService.class));
    }

    private WebSocketSession session(String username, String sessionId) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(sessionId);
        when(session.isOpen()).thenReturn(true);
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("username", username);
        when(session.getAttributes()).thenReturn(attributes);
        return session;
    }

    private String callRequest(String target, String callId) {
        return "{\"type\":\"call_request\",\"target\":\"" + target + "\",\"callId\":\"" + callId
                + "\",\"offer\":{\"type\":\"offer\",\"sdp\":\"v=0\\r\\no=- 1 1 IN IP4 127.0.0.1\\r\\n\"}}";
    }

    private String singleMessage(WebSocketSession session) throws Exception {
        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(session).sendMessage(captor.capture());
        return captor.getValue().getPayload();
    }

    // ---------------- 基线：先打先占 ----------------

    @Test
    void firstCallerGetsThrough_andBothSidesGetNotified() throws Exception {
        WebSocketSession alice = session("alice", "s-alice");
        WebSocketSession bob = session("bob", "s-bob");
        handler.afterConnectionEstablished(alice);
        handler.afterConnectionEstablished(bob);

        when(callRegistry.currentCall("alice")).thenReturn(null);
        when(callRegistry.currentCall("bob")).thenReturn(null);
        when(callRegistry.tryCreate("call-ab", "alice", "bob")).thenReturn(1);

        handler.handleTextMessage(alice, new TextMessage(callRequest("bob", "call-ab")));

        assertTrue(singleMessage(bob).contains("\"type\":\"call_request\""));
        assertTrue(singleMessage(bob).contains("\"callId\":\"call-ab\""));
        assertTrue(singleMessage(alice).contains("\"type\":\"call_ringing\""));
    }

    // ---------------- 场景 1：A 正在呼叫 B，C 打给 A ----------------

    @Test
    void thirdPartyCallingTheCallerIsRejected() throws Exception {
        WebSocketSession alice = session("alice", "s-alice");
        WebSocketSession bob = session("bob", "s-bob");
        WebSocketSession carol = session("carol", "s-carol");
        handler.afterConnectionEstablished(alice);
        handler.afterConnectionEstablished(bob);
        handler.afterConnectionEstablished(carol);

        // A 已拨打 B，B 还在振铃（未接听）
        VoiceCallRegistry.Call ringing =
                new VoiceCallRegistry.Call("call-ab", "alice", "bob", VoiceCallRegistry.STATE_RINGING, 1L, 0L);
        when(callRegistry.currentCall("alice")).thenReturn(ringing); // 主叫侧同样被占用
        when(callRegistry.currentCall("carol")).thenReturn(null);

        handler.handleTextMessage(carol, new TextMessage(callRequest("alice", "call-ca")));

        String busy = singleMessage(carol);
        assertTrue(busy.contains("\"type\":\"user_busy\""));
        assertTrue(busy.contains("\"from\":\"alice\""));
        // 必须回带 C 自己的 callId，否则 C 端无法把这次失败与自己的呼叫对应起来
        assertTrue(busy.contains("\"callId\":\"call-ca\""));
        // A 是在呼叫别人、不是通话中，提示要能区分
        assertTrue(busy.contains("\"reason\":\"calling\""));

        verify(alice, never()).sendMessage(any());
        verify(bob, never()).sendMessage(any());
        // 拒绝路径不能碰正在进行的通话
        verify(callRegistry, never()).tryCreate(any(), any(), any());
        verify(callRegistry, never()).end(any());
        verify(callRegistry, never()).markEstablished(any());
    }

    // ---------------- 场景 2：A 正在呼叫 B，C 也打给 B ----------------

    @Test
    void thirdPartyCallingTheRingingCalleeIsRejected() throws Exception {
        WebSocketSession alice = session("dave", "s-dave");
        WebSocketSession bob = session("erin", "s-erin");
        WebSocketSession carol = session("frank", "s-frank");
        handler.afterConnectionEstablished(alice);
        handler.afterConnectionEstablished(bob);
        handler.afterConnectionEstablished(carol);

        VoiceCallRegistry.Call ringing =
                new VoiceCallRegistry.Call("call-de", "dave", "erin", VoiceCallRegistry.STATE_RINGING, 1L, 0L);
        when(callRegistry.currentCall("erin")).thenReturn(ringing); // 被叫已被占用
        when(callRegistry.currentCall("frank")).thenReturn(null);

        handler.handleTextMessage(carol, new TextMessage(callRequest("erin", "call-fe")));

        String busy = singleMessage(carol);
        assertTrue(busy.contains("\"type\":\"user_busy\""));
        assertTrue(busy.contains("\"from\":\"erin\""));
        assertTrue(busy.contains("\"callId\":\"call-fe\""));
        // B 正在被别人振铃，不是通话中
        assertTrue(busy.contains("\"reason\":\"ringing\""));

        verify(alice, never()).sendMessage(any());
        // 关键：正在振铃的被叫不能收到第二通来电
        verify(bob, never()).sendMessage(any());
        verify(callRegistry, never()).tryCreate(any(), any(), any());
        verify(callRegistry, never()).end(any());
    }

    // ---------------- 竞态：两人同时打给同一个人，晚到的那个被 Lua 拦下 ----------------

    @Test
    void lateCallerGetsBusyWhenCreationLosesTheRace() throws Exception {
        WebSocketSession grace = session("grace", "s-grace");
        WebSocketSession heidi = session("heidi", "s-heidi");
        WebSocketSession ivan = session("ivan", "s-ivan");
        handler.afterConnectionEstablished(grace);
        handler.afterConnectionEstablished(heidi);
        handler.afterConnectionEstablished(ivan);

        // 检查时双方都空闲，写状态时才发生抢占：tryCreate 返回 0 表示被叫已被别人占住
        when(callRegistry.currentCall("grace")).thenReturn(null);
        when(callRegistry.currentCall("heidi")).thenReturn(null);
        when(callRegistry.currentCall("ivan")).thenReturn(null);
        when(callRegistry.tryCreate("call-ih", "ivan", "heidi")).thenReturn(0);

        handler.handleTextMessage(ivan, new TextMessage(callRequest("heidi", "call-ih")));

        assertTrue(singleMessage(ivan).contains("\"type\":\"user_busy\""));
        verify(heidi, never()).sendMessage(any());
        verify(grace, never()).sendMessage(any());
    }

    // ---------------- 被叫真的离线时才回 user_offline ----------------

    @Test
    void offlineFlagIsReportedWhenCalleeHasNoSessionAnywhere() throws Exception {
        WebSocketSession judy = session("judy", "s-judy");
        handler.afterConnectionEstablished(judy);

        when(callRegistry.currentCall("judy")).thenReturn(null);
        when(nodeRegistry.lookup(eq(UserNodeRegistry.NAMESPACE_VOICE), eq("mallory"))).thenReturn(null);

        handler.handleTextMessage(judy, new TextMessage(callRequest("mallory", "call-jm")));

        assertTrue(singleMessage(judy).contains("\"type\":\"user_offline\""));
        verify(callRegistry, never()).tryCreate(any(), any(), any());
    }

    // ---------------- 勿扰用户（语音连接已断开，等同离线）直接拒绝并回 user_dnd ----------------

    @Test
    void dndCalleeIsRejectedWithDndSignalInsteadOfOffline() throws Exception {
        WebSocketSession judy = session("judy", "s-judy");
        handler.afterConnectionEstablished(judy);

        when(callRegistry.currentCall("judy")).thenReturn(null);
        when(nodeRegistry.lookup(eq(UserNodeRegistry.NAMESPACE_VOICE), eq("mallory"))).thenReturn(null);
        // 勿扰：连接断开后在线表查不到，但服务端状态为勿扰
        when(dndService.isDnd("mallory")).thenReturn(true);

        handler.handleTextMessage(judy, new TextMessage(callRequest("mallory", "call-jd")));

        assertTrue(singleMessage(judy).contains("\"type\":\"user_dnd\""));
        verify(callRegistry, never()).tryCreate(any(), any(), any());
    }
}
