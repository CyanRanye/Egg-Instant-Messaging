package com.im.pivot.monitor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketSession;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SessionRegistry 单元测试：验证 WebSocket 真实连接的注册/注销/汇总，
 * 以及直播通道 host/audience 角色细分。
 */
class SessionRegistryTest {

    private static final String CHAT = "/wss/chat";
    private static final String LIVE = "/wss/live-stream";

    private SessionRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new SessionRegistry();
    }

    @AfterEach
    void tearDown() {
        // 静态 instance 由构造器写入，测试结束后不影响其他用例
        SessionRegistry.get(); // no-op, keep instance consistent
    }

    private WebSocketSession session(String id) {
        WebSocketSession s = mock(WebSocketSession.class);
        when(s.getId()).thenReturn(id);
        // report() 只统计仍 open 的连接，测试默认视为存活
        when(s.isOpen()).thenReturn(true);
        return s;
    }

    private WebSocketSession session(String id, String username) {
        WebSocketSession s = session(id);
        when(s.getAttributes()).thenReturn(Map.of("username", username));
        return s;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> endpointFor(String channel) {
        List<Map<String, Object>> endpoints = (List<Map<String, Object>>) registry.report().get("endpoints");
        return endpoints.stream()
                .filter(e -> channel.equals(e.get("channel")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("缺少通道: " + channel));
    }

    @Test
    void registerAndReport_countsConnections() {
        registry.register(CHAT, session("s1"));
        registry.register(CHAT, session("s2"));

        assertEquals(2, endpointFor(CHAT).get("count"));
        assertEquals(2, registry.report().get("total"));
    }

    @Test
    void unregister_removesConnection() {
        WebSocketSession s1 = session("s1");
        WebSocketSession s2 = session("s2");
        registry.register(CHAT, s1);
        registry.register(CHAT, s2);
        registry.unregister(CHAT, s1);

        assertEquals(1, endpointFor(CHAT).get("count"));
        assertEquals(1, registry.report().get("total"));
    }

    @Test
    void register_ignoresNullSessionOrChannel() {
        registry.register(null, session("s1"));
        registry.register(CHAT, null);
        WebSocketSession noId = mock(WebSocketSession.class);
        when(noId.getId()).thenReturn(null);
        registry.register(CHAT, noId);

        assertEquals(0, endpointFor(CHAT).get("count"));
    }

    @Test
    void liveStream_reportBreaksDownHostAndAudience() {
        WebSocketSession host = session("h1");
        WebSocketSession audience1 = session("a1");
        WebSocketSession audience2 = session("a2");
        registry.register(LIVE, host);
        registry.register(LIVE, audience1);
        registry.register(LIVE, audience2);
        registry.setRole(LIVE, "h1", "host");
        registry.setRole(LIVE, "a1", "audience");
        registry.setRole(LIVE, "a2", "audience");

        Map<String, Object> live = endpointFor(LIVE);
        assertEquals(3, live.get("count"));
        assertEquals(1, live.get("host"));
        assertEquals(2, live.get("audience"));
    }

    @Test
    void report_summarizesAllChannels() {
        registry.register(CHAT, session("s1"));
        registry.register(LIVE, session("l1"));

        Map<String, Object> report = registry.report();
        assertEquals(2, report.get("total"));
        assertTrue(report.containsKey("timestamp"));
    }

    /** 主动登出：该账号的所有连接必须被关闭，监控立刻归零 */
    @Test
    void closeUserSessions_closesAllConnectionsAndReportBecomesZero() throws Exception {
        WebSocketSession chat = session("c1", "alice");
        WebSocketSession live = session("v1", "alice");
        registry.register(CHAT, chat);
        registry.register(LIVE, live);

        assertEquals(2, registry.closeUserSessions("alice"));

        verify(chat).close(any());
        verify(live).close(any());
        assertEquals(0, registry.report().get("total"), "登出后监控必须归零");
        assertEquals(0, registry.countUserSessions("alice"));
    }

    /** 顶号：同样要立刻摘除通道登记，不能等关闭回调 */
    @Test
    void kickUser_removesChannelEntriesImmediately() throws Exception {
        WebSocketSession s1 = session("s1", "bob");
        WebSocketSession s2 = session("s2", "bob");
        registry.register(CHAT, s1);
        registry.register(LIVE, s2);

        assertEquals(2, registry.kickUser("bob", "其他设备登录"));

        verify(s1).close(any());
        verify(s2).close(any());
        assertEquals(0, registry.report().get("total"));
    }

    /** 关闭回调丢失时，report 不应继续统计已关闭连接，并顺手摘除 */
    @Test
    void report_excludesClosedSessionAndPrunesIt() {
        WebSocketSession s = session("dead");
        when(s.isOpen()).thenReturn(true, false);
        registry.register(CHAT, s);

        assertEquals(1, endpointFor(CHAT).get("count"));
        assertEquals(0, endpointFor(CHAT).get("count"), "已关闭连接不应再被统计");
    }
}