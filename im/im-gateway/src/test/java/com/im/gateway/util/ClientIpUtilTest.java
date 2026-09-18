package com.im.gateway.util;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;

import java.net.InetSocketAddress;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * ClientIpUtil 单元测试：验证客户端真实 IP 解析逻辑，
 * 主要覆盖公网 RemoteAddress 优先、X-Forwarded-For 回退取公网、内网/空值等场景。
 */
class ClientIpUtilTest {

    private ServerWebExchange exchange(MockServerHttpRequest.BaseBuilder<?> builder) {
        return MockServerWebExchange.from(builder.build());
    }

    @Test
    void shouldPreferPublicRemoteAddress() {
        ServerWebExchange exchange = exchange(MockServerHttpRequest.get("/a")
                .remoteAddress(new InetSocketAddress("8.8.8.8", 1234)));
        assertEquals("8.8.8.8", ClientIpUtil.resolveClientIp(exchange));
    }

    @Test
    void shouldFallbackToForwardedForWhenRemoteIsPrivate() {
        ServerWebExchange exchange = exchange(MockServerHttpRequest.get("/a")
                .remoteAddress(new InetSocketAddress("192.168.1.10", 1234))
                .header("X-Forwarded-For", "10.0.0.1, 114.114.114.114"));
        assertEquals("114.114.114.114", ClientIpUtil.resolveClientIp(exchange));
    }

    @Test
    void shouldTakeFirstPublicIpFromForwardedForList() {
        ServerWebExchange exchange = exchange(MockServerHttpRequest.get("/a")
                .remoteAddress(new InetSocketAddress("172.16.0.8", 1234))
                .header("X-Forwarded-For", "192.168.0.2, 1.2.3.4, 5.6.7.8"));
        assertEquals("1.2.3.4", ClientIpUtil.resolveClientIp(exchange));
    }

    @Test
    void shouldReturnRemoteWhenForwardedContainsNoPublicIp() {
        ServerWebExchange exchange = exchange(MockServerHttpRequest.get("/a")
                .remoteAddress(new InetSocketAddress("10.1.1.1", 1234))
                .header("X-Forwarded-For", "192.168.1.1, 10.0.0.2"));
        assertEquals("10.1.1.1", ClientIpUtil.resolveClientIp(exchange));
    }

    @Test
    void shouldUseForwardedPublicWhenRemoteIsNull() {
        ServerWebExchange exchange = exchange(MockServerHttpRequest.get("/a")
                .header("X-Forwarded-For", "114.114.114.114"));
        assertEquals("114.114.114.114", ClientIpUtil.resolveClientIp(exchange));
    }

    @Test
    void shouldReturnEmptyWhenNeitherRemoteNorForwardedProvidePublicIp() {
        ServerWebExchange exchange = exchange(MockServerHttpRequest.get("/a"));
        assertEquals("", ClientIpUtil.resolveClientIp(exchange));
    }

    @Test
    void shouldIgnoreIpv6RemoteAndFallbackToForwarded() {
        ServerWebExchange exchange = exchange(MockServerHttpRequest.get("/a")
                .remoteAddress(new InetSocketAddress("::1", 1234))
                .header("X-Forwarded-For", "223.5.5.5"));
        assertEquals("223.5.5.5", ClientIpUtil.resolveClientIp(exchange));
    }

    @Test
    void shouldReturnRemoteWhenForwardedHeaderIsBlank() {
        ServerWebExchange exchange = exchange(MockServerHttpRequest.get("/a")
                .remoteAddress(new InetSocketAddress("8.4.4.4", 1234))
                .header("X-Forwarded-For", "   "));
        assertEquals("8.4.4.4", ClientIpUtil.resolveClientIp(exchange));
    }
}