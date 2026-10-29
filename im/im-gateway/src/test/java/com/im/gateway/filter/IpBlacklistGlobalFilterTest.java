package com.im.gateway.filter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * IpBlacklistGlobalFilter 单元测试：
 * 覆盖命中黑名单返回 403、未命中放行、Redis 值为 null、Redis 异常 fail-open、空 IP 放行等分支；
 * 以及本地缓存生效后「同一 IP 只回源一次」「并发未命中被合并」的行为。
 */
class IpBlacklistGlobalFilterTest {

    private StringRedisTemplate redisTemplate;
    private IpBlacklistCache cache;
    private IpBlacklistGlobalFilter filter;

    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        // 每个用例独立缓存实例，避免用例之间互相污染
        cache = new IpBlacklistCache(30, 1000, 2);
        filter = new IpBlacklistGlobalFilter(redisTemplate, cache);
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
    void shouldNotCacheFailureSoNextRequestRetriesRedis() {
        when(redisTemplate.hasKey(anyString()))
                .thenThrow(new RuntimeException("redis down"))
                .thenReturn(false);
        GatewayFilterChain chain = e -> Mono.empty();

        StepVerifier.create(filter.filter(exchange("8.8.8.8"), chain)).verifyComplete();
        StepVerifier.create(filter.filter(exchange("8.8.8.8"), chain)).verifyComplete();

        verify(redisTemplate, times(2)).hasKey("ip:blacklist:8.8.8.8");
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
    void shouldHitCacheOnSecondRequestWithoutRedisCall() {
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        GatewayFilterChain chain = e -> Mono.empty();

        StepVerifier.create(filter.filter(exchange("8.8.8.8"), chain)).verifyComplete();
        StepVerifier.create(filter.filter(exchange("8.8.8.8"), chain)).verifyComplete();
        StepVerifier.create(filter.filter(exchange("8.8.8.8"), chain)).verifyComplete();

        verify(redisTemplate, times(1)).hasKey("ip:blacklist:8.8.8.8");
        assertEquals(2, cache.hitCount(), "后两次应命中本地缓存");
    }

    @Test
    void shouldCacheBlacklistedResultToo() {
        when(redisTemplate.hasKey(anyString())).thenReturn(true);
        GatewayFilterChain chain = e -> Mono.empty();

        for (int i = 0; i < 3; i++) {
            MockServerWebExchange ex = exchange("8.8.8.8");
            StepVerifier.create(filter.filter(ex, chain)).verifyComplete();
            assertEquals(HttpStatus.FORBIDDEN, ex.getResponse().getStatusCode());
        }

        verify(redisTemplate, times(1)).hasKey("ip:blacklist:8.8.8.8");
    }

    @Test
    void shouldCoalesceConcurrentMissesForSameIp() {
        AtomicInteger loads = new AtomicInteger();
        when(redisTemplate.hasKey(anyString())).thenAnswer(inv -> {
            loads.incrementAndGet();
            Thread.sleep(200); // 拉长回源耗时，制造并发窗口
            return false;
        });
        GatewayFilterChain chain = e -> Mono.empty();

        StepVerifier.create(
                        Flux.range(0, 12)
                                .flatMap(i -> filter.filter(exchange("8.8.8.8"), chain))
                                .then())
                .verifyComplete();

        assertEquals(1, loads.get(), "同一 IP 的并发未命中应合并成一次 Redis 查询");
    }

    @Test
    void shouldHaveOrderLowerThanAuthFilter() {
        assertEquals(-200, filter.getOrder());
    }
}
