package com.im.gateway.filter;

import com.im.common.jwt.JwtVerifier;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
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
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AuthGlobalFilter 单元测试：
 * 覆盖白名单放行、X-Real-IP 注入、X-Internal-Secret 剥离、HTTP/WebSocket 未授权 401、
 * 本地验签成功注入 X-Username、非法/过期 token 返回 401、WebSocket query token 鉴权等分支。
 * 使用与 im-auth 相同的 HS512 密钥在测试内签发 token，验证网关本地验签，无需网络调用。
 */
class AuthGlobalFilterTest {

    // 64 字节 Base64 密钥（HS512 要求密钥长度不小于 64 字节）
    private static final String SECRET_KEY =
            Base64.getEncoder().encodeToString(new byte[64]);
    private static final Key SIGNING_KEY =
            Keys.hmacShaKeyFor(Base64.getDecoder().decode(SECRET_KEY));

    private AuthGlobalFilter filter;

    @BeforeEach
    void setUp() {
        filter = new AuthGlobalFilter(new JwtVerifier(SECRET_KEY));
    }

    private String token(String subject, long ttlMillis) {
        return Jwts.builder()
                .setSubject(subject)
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + ttlMillis))
                .signWith(SIGNING_KEY, SignatureAlgorithm.HS512)
                .compact();
    }

    private MockServerWebExchange exchange(String path) {
        return MockServerWebExchange.from(MockServerHttpRequest.get(path)
                .remoteAddress(new InetSocketAddress("1.2.3.4", 1234)));
    }

    private GatewayFilterChain chain(AtomicReference<ServerWebExchange> captured) {
        return e -> {
            captured.set(e);
            return Mono.empty();
        };
    }

    @Test
    void shouldPassThroughWhiteListedPathWithoutAuth() {
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = exchange("/api/users/login");

        StepVerifier.create(filter.filter(exchange, chain(captured))).verifyComplete();

        assertTrue(captured.get() != null, "白名单路径应直接放行");
        assertNull(exchange.getResponse().getStatusCode(), "放行时不应设置状态码");
    }

    @Test
    void shouldPassThroughExactMatchPath() {
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = exchange("/api/users/register");

        StepVerifier.create(filter.filter(exchange, chain(captured))).verifyComplete();
        assertTrue(captured.get() != null, "精确匹配白名单路径应直接放行");
    }

    @Test
    void shouldInjectRealIpAndStripForgedInternalHeaders() {
        // 带伪造内部密钥头/身份头的请求，白名单放行时也应剥离这些头并注入 X-Real-IP
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/users/login")
                .remoteAddress(new InetSocketAddress("1.2.3.4", 1234))
                .header("X-Internal-Secret", "forged")
                .header("X-Username", "forged-user"));
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();

        StepVerifier.create(filter.filter(exchange, chain(captured))).verifyComplete();

        ServerWebExchange received = captured.get();
        assertEquals("1.2.3.4", received.getRequest().getHeaders().getFirst("X-Real-IP"));
        assertNull(received.getRequest().getHeaders().getFirst("X-Internal-Secret"),
                "外部透传的 X-Internal-Secret 应被剥离");
        assertNull(received.getRequest().getHeaders().getFirst("X-Username"),
                "外部透传的 X-Username 应被剥离");
    }

    @Test
    void shouldReturn401WhenHttpRequestHasNoAuthorization() {
        MockServerWebExchange exchange = exchange("/api/message/list");

        StepVerifier.create(filter.filter(exchange, e -> Mono.empty())).verifyComplete();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void shouldReturn401WhenAuthorizationSchemeIsNotBearer() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/message/list")
                .header(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz"));

        StepVerifier.create(filter.filter(exchange, e -> Mono.empty())).verifyComplete();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void shouldPassThroughPrefixMatchedWhiteListPath() {
        // 前缀白名单（/uploads/）即使携带非法头也应直接放行
        MockServerWebExchange exchange = exchange("/uploads/a");
        StepVerifier.create(filter.filter(exchange, e -> Mono.empty())).verifyComplete();
        assertNull(exchange.getResponse().getStatusCode(), "/uploads/ 前缀应被白名单放行");
    }

    @Test
    void shouldInjectUsernameAndForwardOnSuccessfulValidation() {
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/message/list")
                // 伪造的 X-Username 必须被验签后的真实身份覆盖
                .header("X-Username", "forged-user")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token("alice", 60_000)));

        StepVerifier.create(filter.filter(exchange, chain(captured))).verifyComplete();

        ServerWebExchange received = captured.get();
        assertTrue(received != null, "认证成功后应继续转发");
        assertEquals("alice", received.getRequest().getHeaders().getFirst("X-Username"),
                "认证成功后应注入 X-Username");
        assertNull(exchange.getResponse().getStatusCode(), "转发成功不应设置状态码");
    }

    @Test
    void shouldReturn401WhenTokenIsMalformed() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/message/list")
                .header(HttpHeaders.AUTHORIZATION, "Bearer stale-token"));

        StepVerifier.create(filter.filter(exchange, e -> Mono.empty())).verifyComplete();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void shouldReturn401WhenTokenIsExpired() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/message/list")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token("alice", -1_000)));

        StepVerifier.create(filter.filter(exchange, e -> Mono.empty())).verifyComplete();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void shouldAuthenticateWebSocketWithTokenFromQuery() {
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/ws/chat")
                .queryParam("token", token("bob", 60_000)));

        StepVerifier.create(filter.filter(exchange, chain(captured))).verifyComplete();

        assertEquals("bob", captured.get().getRequest().getHeaders().getFirst("X-Username"));
    }

    @Test
    void shouldReturn401WhenWebSocketMissingToken() {
        MockServerWebExchange exchange = exchange("/ws/chat");

        StepVerifier.create(filter.filter(exchange, e -> Mono.empty())).verifyComplete();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void shouldHaveOrder() {
        assertEquals(-100, filter.getOrder());
    }
}
