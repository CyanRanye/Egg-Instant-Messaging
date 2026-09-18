package com.im.gateway.filter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.loadbalancer.reactive.ReactorLoadBalancerExchangeFilterFunction;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * AuthGlobalFilter 单元测试：
 * 覆盖白名单放行、X-Real-IP 注入、X-Internal-Secret 剥离、HTTP/WebSocket 未授权 401、
 * im-auth 校验成功注入 X-Username、校验失败及异常 default 401 等分支。
 * 通过注入自定义 webClient 并 Mock ExchangeFunction 拦截 /api/auth/validate 响应，避免真实网络请求。
 */
class AuthGlobalFilterTest {

    private ExchangeFunction exchangeFunction;
    private AuthGlobalFilter filter;

    @BeforeEach
    void setUp() {
        exchangeFunction = mock(ExchangeFunction.class);
        AuthGlobalFilter built = new AuthGlobalFilter(mock(ReactorLoadBalancerExchangeFilterFunction.class));
        ReflectionTestUtils.setField(built, "webClient",
                WebClient.builder().exchangeFunction(exchangeFunction).build());
        filter = built;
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

    private void stubAuthResponse(HttpStatus status, String body) {
        when(exchangeFunction.exchange(any())).thenReturn(Mono.just(ClientResponse.create(status)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body(body)
                .build()));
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
    void shouldInjectRealIpAndStripInternalSecret() {
        // 带伪造内部密钥头的请求，白名单放行时也应剥离该头并注入 X-Real-IP
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/users/login")
                .remoteAddress(new InetSocketAddress("1.2.3.4", 1234))
                .header("X-Internal-Secret", "forged"));
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();

        StepVerifier.create(filter.filter(exchange, chain(captured))).verifyComplete();

        ServerWebExchange received = captured.get();
        assertEquals("1.2.3.4", received.getRequest().getHeaders().getFirst("X-Real-IP"));
        assertNull(received.getRequest().getHeaders().getFirst("X-Internal-Secret"),
                "外部透传的 X-Internal-Secret 应被剥离");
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
        stubAuthResponse(HttpStatus.OK, "{\"code\":200,\"message\":\"ok\",\"data\":{\"username\":\"alice\"}}");
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/message/list")
                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"));

        StepVerifier.create(filter.filter(exchange, chain(captured))).verifyComplete();

        ServerWebExchange received = captured.get();
        assertTrue(received != null, "认证成功后应继续转发");
        assertEquals("alice", received.getRequest().getHeaders().getFirst("X-Username"),
                "认证成功后应注入 X-Username");
        assertNull(exchange.getResponse().getStatusCode(), "转发成功不应设置状态码");
    }

    @Test
    void shouldReturn401WhenValidationResponseHasNoUsername() {
        stubAuthResponse(HttpStatus.OK, "{\"code\":200,\"message\":\"ok\",\"data\":{}}");
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/message/list")
                .header(HttpHeaders.AUTHORIZATION, "Bearer stale-token"));

        StepVerifier.create(filter.filter(exchange, e -> Mono.empty())).verifyComplete();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void shouldReturn401WhenAuthServiceCallFails() {
        when(exchangeFunction.exchange(any())).thenReturn(Mono.error(new RuntimeException("im-auth 不可用")));
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/message/list")
                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"));

        StepVerifier.create(filter.filter(exchange, e -> Mono.empty())).verifyComplete();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void shouldAuthenticateWebSocketWithTokenFromQuery() {
        stubAuthResponse(HttpStatus.OK, "{\"code\":200,\"message\":\"ok\",\"data\":{\"username\":\"bob\"}}");
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/ws/chat")
                .queryParam("token", "ws-token"));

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