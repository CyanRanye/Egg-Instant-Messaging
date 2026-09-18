package com.im.pivot.util;

import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * IpUtils 单元测试：验证公网 IPv4 判断与 HTTP/WebSocket 真实 IP 获取的优先级策略。
 */
class IpUtilsTest {

    // ---------- isPublicIpv4 ----------

    @Test
    void isPublicIpv4_returnsTrueForPublicAddress() {
        assertTrue(IpUtils.isPublicIpv4("8.8.8.8"));
        assertTrue(IpUtils.isPublicIpv4("172.32.0.1"));
        assertTrue(IpUtils.isPublicIpv4("100.128.0.1"));
        assertTrue(IpUtils.isPublicIpv4("223.5.5.5"));
    }

    @Test
    void isPublicIpv4_returnsFalseForPrivateAndReserved() {
        assertFalse(IpUtils.isPublicIpv4("10.0.0.1"));
        assertFalse(IpUtils.isPublicIpv4("127.0.0.1"));
        assertFalse(IpUtils.isPublicIpv4("192.168.1.1"));
        assertFalse(IpUtils.isPublicIpv4("172.16.0.1"));
        assertFalse(IpUtils.isPublicIpv4("172.31.255.1"));
        assertFalse(IpUtils.isPublicIpv4("169.254.1.1"));
        assertFalse(IpUtils.isPublicIpv4("100.64.0.1"));
    }

    @Test
    void isPublicIpv4_returnsFalseForInvalidInput() {
        assertFalse(IpUtils.isPublicIpv4(null));
        assertFalse(IpUtils.isPublicIpv4(""));
        assertFalse(IpUtils.isPublicIpv4("::1"));
        assertFalse(IpUtils.isPublicIpv4("0.1.2.3"));
        assertFalse(IpUtils.isPublicIpv4("224.0.0.1"));
        assertFalse(IpUtils.isPublicIpv4("not-an-ip"));
        assertFalse(IpUtils.isPublicIpv4("1.2.3"));
        assertFalse(IpUtils.isPublicIpv4("1.2.3.4.5"));
    }

    // ---------- getClientIp(HttpServletRequest) ----------

    @Test
    void httpIp_prefersPublicRealIp() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("X-Real-IP", "8.8.8.8");
        req.addHeader("X-Client-Public-IP", "6.6.6.6");
        assertEquals("8.8.8.8", IpUtils.getClientIp(req));
    }

    @Test
    void httpIp_usesClientPublicIpWhenRealIpIsPrivate() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("X-Real-IP", "192.168.1.10");
        req.addHeader("X-Client-Public-IP", "6.6.6.6");
        assertEquals("6.6.6.6", IpUtils.getClientIp(req));
    }

    @Test
    void httpIp_fallsBackToForwardedFirstPart() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("X-Real-IP", "10.0.0.1");
        req.addHeader("X-Forwarded-For", "1.1.1.1, 2.2.2.2");
        assertEquals("1.1.1.1", IpUtils.getClientIp(req));
    }

    @Test
    void httpIp_fallsBackToRemoteAddr() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("6.6.6.6");
        assertEquals("6.6.6.6", IpUtils.getClientIp(req));
    }

    @Test
    void httpIp_returnsNullWhenNothingUseful() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("   ");
        assertNull(IpUtils.getClientIp(req));
        assertNull(IpUtils.getClientIp((jakarta.servlet.http.HttpServletRequest) null));
    }

    // ---------- getClientIp(ServerHttpRequest) ----------

    private ServerHttpRequest wsRequest() {
        return new ServletServerHttpRequest(new MockHttpServletRequest());
    }

    private ServerHttpRequest wsRequestWithHeaders(String realIp, String clientPublicIp, String forwarded) {
        MockHttpServletRequest servlet = new MockHttpServletRequest();
        if (realIp != null) servlet.addHeader("X-Real-IP", realIp);
        if (clientPublicIp != null) servlet.addHeader("X-Client-Public-IP", clientPublicIp);
        if (forwarded != null) servlet.addHeader("X-Forwarded-For", forwarded);
        return new ServletServerHttpRequest(servlet);
    }

    @Test
    void wsIp_prefersPublicRealIp() {
        ServerHttpRequest req = wsRequestWithHeaders("8.8.8.8", null, null);
        assertEquals("8.8.8.8", IpUtils.getClientIp(req));
    }

    @Test
    void wsIp_usesClientPublicIpWhenRealIpIsPrivate() {
        ServerHttpRequest req = wsRequestWithHeaders("10.0.0.1", "6.6.6.6", null);
        assertEquals("6.6.6.6", IpUtils.getClientIp(req));
    }

    @Test
    void wsIp_fallsBackToForwardedFirstPart() {
        ServerHttpRequest req = wsRequestWithHeaders("192.168.1.1", null, "1.1.1.1, 2.2.2.2");
        assertEquals("1.1.1.1", IpUtils.getClientIp(req));
    }

    @Test
    void wsIp_fallsBackToRemoteAddress() {
        MockHttpServletRequest servlet = new MockHttpServletRequest();
        servlet.setRemoteAddr("6.6.6.6");
        assertEquals("6.6.6.6", IpUtils.getClientIp(new ServletServerHttpRequest(servlet)));
    }

    @Test
    void wsIp_returnsNullForNullRequest() {
        assertNull(IpUtils.getClientIp((ServerHttpRequest) null));
    }
}