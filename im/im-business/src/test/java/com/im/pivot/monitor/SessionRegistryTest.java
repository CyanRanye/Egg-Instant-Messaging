package com.im.pivot.monitor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketSession;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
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
}