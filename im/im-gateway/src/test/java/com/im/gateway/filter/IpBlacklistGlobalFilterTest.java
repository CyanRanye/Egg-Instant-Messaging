package com.im.gateway.filter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.net.InetSocketAddress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * IpBlacklistGlobalFilter 单元测试：
 * 覆盖命中黑名单返回 403、未命中放行、Redis 值为 null、Redis 异常 fail-open、空 IP 放行等分支。
 */
class IpBlacklistGlobalFilterTest {

    private StringRedisTemplate redisTemplate;
    private IpBlacklistGlobalFilter filter;

    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        filter = new IpBlacklistGlobalFilter(redisTemplate);
    }

    private MockServerWebExchange exchange(String ip) {
        return MockServerWebExchange.from(MockServerHttpRequest.get("/x")
                .remoteAddress(new InetSocketAddress(ip, 1234)));
    }

    @Test
    void shouldReturnForbiddenWhenIpIsBlacklisted() {
        when(redisTemplate.hasKey(anyString())).thenReturn(true);
        MockServerWebExchange exchange = exchange("8.8.8.8");
        boolean[] chainCalled = {false};

        GatewayFilterChain chain = e -> {
            chainCalled[0] = true;
            return Mono.empty();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertFalse(chainCalled[0], "命中黑名单后不应继续转发");
        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
    }

    @Test
    void shouldContinueWhenIpIsNotBlacklisted() {
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        MockServerWebExchange exchange = exchange("114.114.114.114");
        boolean[] chainCalled = {false};

        GatewayFilterChain chain = e -> {
            chainCalled[0] = true;
            return Mono.empty();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertTrue(chainCalled[0], "未命中黑名单应继续转发");
        assertNull(exchange.getResponse().getStatusCode(), "放行时不应设置状态码");
    }

    @Test
    void shouldContinueWhenRedisHasKeyReturnsNull() {
        when(redisTemplate.hasKey(anyString())).thenReturn(null);
        MockServerWebExchange exchange = exchange("8.8.8.8");
        boolean[] chainCalled = {false};

        GatewayFilterChain chain = e -> {
            chainCalled[0] = true;
            return Mono.empty();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();
        assertTrue(chainCalled[0], "null 视为未命中，应放行");
    }

    @Test
    void shouldFailOpenWhenRedisThrows() {
        when(redisTemplate.hasKey(anyString())).thenThrow(new RuntimeException("redis down"));
        MockServerWebExchange exchange = exchange("8.8.8.8");
        boolean[] chainCalled = {false};

        GatewayFilterChain chain = e -> {
            chainCalled[0] = true;
            return Mono.empty();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();
        assertTrue(chainCalled[0], "Redis 异常时应 fail-open 放行");
        assertNull(exchange.getResponse().getStatusCode(), "fail-open 放行时不应设置状态码");
    }

    @Test
    void shouldContinueWhenClientIpIsBlank() {
        // 无 RemoteAddress 且无 X-Forwarded-For 时解析出的 IP 为空串，应直接放行，不访问 Redis
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/x"));
        boolean[] chainCalled = {false};

        GatewayFilterChain chain = e -> {
            chainCalled[0] = true;
            return Mono.empty();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();
        assertTrue(chainCalled[0], "客户端 IP 为空时应放行");
    }

    @Test
    void shouldUseBlacklistKeyPrefix() {
        when(redisTemplate.hasKey("ip:blacklist:8.8.8.8")).thenReturn(true);
        MockServerWebExchange exchange = exchange("8.8.8.8");
        GatewayFilterChain chain = e -> Mono.empty();

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();
        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
    }

    @Test
    void shouldHaveOrderLowerThanAuthFilter() {
        assertEquals(-200, filter.getOrder());
    }
}