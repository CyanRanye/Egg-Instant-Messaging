package com.im.gateway.filter;

import com.im.common.jwt.JwtVerifier;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import java.net.InetSocketAddress;
import java.security.Key;
import java.util.Base64;
import java.util.Date;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 鉴权链路（网关本地验签）放行/拦截验证。
 * 关注点：无 token、假 token（签名错误/结构非法）、过期 token 是否还能穿过网关到达业务，
 * 以及网关对这些请求实际返回什么。
 */
class AuthGatewayChainTest {

    // 网关与 im-auth 共享的 HS512 密钥（64 字节 Base64）
    private static final String SECRET_KEY = Base64.getEncoder().encodeToString(new byte[64]);
    private static final Key SIGNING_KEY =
            Keys.hmacShaKeyFor(Base64.getDecoder().decode(SECRET_KEY));

    // 攻击者手里的另一把密钥，用于伪造 token
    private static final Key FORGED_KEY =
            Keys.hmacShaKeyFor(Base64.getDecoder().decode(
                    Base64.getEncoder().encodeToString(new byte[]{1, 2, 3, 4, 5, 6, 7, 8,
                            9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24,
                            25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40,
                            41, 42, 43, 44, 45, 46, 47, 48, 49, 50, 51, 52, 53, 54, 55, 56,
                            57, 58, 59, 60, 61, 62, 63, 64})));

    private AuthGlobalFilter filter;
    private AtomicInteger downstreamCalls;

    @BeforeEach
    void setUp() {
        filter = new AuthGlobalFilter(new JwtVerifier(SECRET_KEY));
        downstreamCalls = new AtomicInteger();
    }

    /** 记录下游业务是否被调用，用于证明请求没有穿过网关 */
    private GatewayFilterChain countingChain(AtomicReference<ServerWebExchange> captured) {
        return exchange -> {
            downstreamCalls.incrementAndGet();
            captured.set(exchange);
            return Mono.empty();
        };
    }

    private String token(Key key, String subject, long ttlMillis) {
        return Jwts.builder()
                .setSubject(subject)
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + ttlMillis))
                .signWith(key, SignatureAlgorithm.HS512)
                .compact();
    }

    private MockServerWebExchange httpRequest(String authorization) {
        MockServerHttpRequest.BaseBuilder<?> builder = MockServerHttpRequest
                .get("/api/message/list")
                .remoteAddress(new InetSocketAddress("1.2.3.4", 1234));
        if (authorization != null) {
            builder.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return MockServerWebExchange.from(builder.build());
    }

    private MockServerWebExchange wsRequest(String token) {
        MockServerHttpRequest.BaseBuilder<?> builder = MockServerHttpRequest
                .get("/ws/chat")
                .remoteAddress(new InetSocketAddress("1.2.3.4", 1234));
        if (token != null) {
            builder.queryParam("token", token);
        }
        return MockServerWebExchange.from(builder.build());
    }

    /** 断言：网关 401、响应体为空、业务链未被调用 */
    private void assertBlocked(MockServerWebExchange exchange) {
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode(),
                "网关应返回 401");
        assertEquals("", exchange.getResponse().getBodyAsString().block(),
                "401 响应体应为空");
        assertEquals(0, downstreamCalls.get(), "请求不应到达业务层");
    }

    // ---------------- 无 token ----------------

    @Test
    @DisplayName("HTTP 无 Authorization：401，不得到达业务")
    void httpWithoutTokenShouldBeBlocked() {
        MockServerWebExchange exchange = httpRequest(null);

        StepVerifier.create(filter.filter(exchange, countingChain(new AtomicReference<>())))
                .verifyComplete();

        assertBlocked(exchange);
    }

    @Test
    @DisplayName("HTTP Authorization 缺少 Bearer 前缀：401，不得到达业务")
    void httpWithoutBearerPrefixShouldBeBlocked() {
        MockServerWebExchange exchange = httpRequest(token(SIGNING_KEY, "alice", 60_000));

        StepVerifier.create(filter.filter(exchange, countingChain(new AtomicReference<>())))
                .verifyComplete();

        assertBlocked(exchange);
    }

    @Test
    @DisplayName("WebSocket 无 token 查询参数：401，不得到达业务")
    void wsWithoutTokenShouldBeBlocked() {
        MockServerWebExchange exchange = wsRequest(null);

        StepVerifier.create(filter.filter(exchange, countingChain(new AtomicReference<>())))
                .verifyComplete();

        assertBlocked(exchange);
    }

    // ---------------- 假 token ----------------

    @Test
    @DisplayName("假 token（结构合法但用别的密钥签名）：401，不得到达业务")
    void forgedSignatureShouldBeBlocked() {
        MockServerWebExchange exchange = httpRequest(
                "Bearer " + token(FORGED_KEY, "alice", 60_000));

        StepVerifier.create(filter.filter(exchange, countingChain(new AtomicReference<>())))
                .verifyComplete();

        assertBlocked(exchange);
    }

    @Test
    @DisplayName("假 token（非 JWT 的随机字符串）：401，不得到达业务")
    void garbageTokenShouldBeBlocked() {
        MockServerWebExchange exchange = httpRequest("Bearer this-is-not-a-jwt");

        StepVerifier.create(filter.filter(exchange, countingChain(new AtomicReference<>())))
                .verifyComplete();

        assertBlocked(exchange);
    }

    @Test
    @DisplayName("WebSocket 假 token：401，不得到达业务")
    void wsForgedTokenShouldBeBlocked() {
        MockServerWebExchange exchange = wsRequest(token(FORGED_KEY, "alice", 60_000));

        StepVerifier.create(filter.filter(exchange, countingChain(new AtomicReference<>())))
                .verifyComplete();

        assertBlocked(exchange);
    }

    // ---------------- 过期 token ----------------

    @Test
    @DisplayName("过期 token（签名合法但 exp 已过）：401，不得到达业务")
    void expiredTokenShouldBeBlocked() {
        MockServerWebExchange exchange = httpRequest(
                "Bearer " + token(SIGNING_KEY, "alice", -1_000));

        StepVerifier.create(filter.filter(exchange, countingChain(new AtomicReference<>())))
                .verifyComplete();

        assertBlocked(exchange);
    }

    @Test
    @DisplayName("WebSocket 过期 token：401，不得到达业务")
    void wsExpiredTokenShouldBeBlocked() {
        MockServerWebExchange exchange = wsRequest(token(SIGNING_KEY, "alice", -1_000));

        StepVerifier.create(filter.filter(exchange, countingChain(new AtomicReference<>())))
                .verifyComplete();

        assertBlocked(exchange);
    }

    // ---------------- 对照组：合法 token ----------------

    @Test
    @DisplayName("合法 token：放行到业务，注入 X-Username，不设置状态码")
    void validTokenShouldReachBusiness() {
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = httpRequest(
                "Bearer " + token(SIGNING_KEY, "alice", 60_000));

        StepVerifier.create(filter.filter(exchange, countingChain(captured))).verifyComplete();

        assertNotNull(captured.get(), "合法 token 应继续转发到业务");
        assertEquals("alice", captured.get().getRequest().getHeaders().getFirst("X-Username"));
        assertNull(exchange.getResponse().getStatusCode(), "放行时不应设置状态码");
    }

    @Test
    @DisplayName("合法签名但用户不存在：网关仍放行（只验签，不查用户）")
    void validSignatureForUnknownUserStillPassesGateway() {
        // 说明：与改造前的远程 /api/auth/validate 一致，网关不校验用户是否存在；
        // 攻击者无法伪造签名，因此该场景只可能由持有密钥的内部方产生。
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = httpRequest(
                "Bearer " + token(SIGNING_KEY, "ghost-user", 60_000));

        StepVerifier.create(filter.filter(exchange, countingChain(captured))).verifyComplete();

        assertNotNull(captured.get(), "签名合法的 token 会通过网关");
        assertEquals("ghost-user",
                captured.get().getRequest().getHeaders().getFirst("X-Username"));
    }
}
