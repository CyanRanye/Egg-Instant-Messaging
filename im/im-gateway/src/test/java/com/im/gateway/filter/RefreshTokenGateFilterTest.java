package com.im.gateway.filter;

import com.im.common.jwt.JwtVerifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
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
 * RefreshTokenGateFilter 单元测试。
 *
 * 覆盖三条防线：匿名请求就地 401、伪造/过期 Cookie 就地 401、签名合法请求按 IP 限流；
 * 以及开关关闭、非目标路径这两类不该干扰主链路的旁路行为。
 */
class RefreshTokenGateFilterTest {

    private static final String PATH = "/api/auth/refreshToken";
    private static final String IP = "8.8.8.8";
    private static final String VALID_TOKEN = "valid-refresh-token";

    private JwtVerifier jwtVerifier;

    @BeforeEach
    void setUp() {
        jwtVerifier = mock(JwtVerifier.class);
        // 只有 VALID_TOKEN 视作验签通过，其余一律当作伪造/过期
        when(jwtVerifier.verify(anyString()))
                .thenAnswer(inv -> VALID_TOKEN.equals(inv.getArgument(0)) ? "alice" : null);
    }

    /** 记录链路是否被继续执行的简易 chain */
    private static final class RecordingChain implements GatewayFilterChain {
        private boolean called;

        @Override
        public Mono<Void> filter(ServerWebExchange exchange) {
            called = true;
            return Mono.empty();
        }
    }

    private MockServerWebExchange exchange(String path, String cookieValue) {
        MockServerHttpRequest.BaseBuilder<?> builder = MockServerHttpRequest.post(path)
                .remoteAddress(new InetSocketAddress(IP, 1234));
        if (cookieValue != null) {
            builder = builder.cookie(new HttpCookie(RefreshTokenGateFilter.COOKIE_NAME, cookieValue));
        }
        return MockServerWebExchange.from(builder.build());
    }

    private RefreshTokenGateFilter filter(boolean enabled, int perMinute) {
        return new RefreshTokenGateFilter(enabled, perMinute, jwtVerifier);
    }

    @Test
    void 无Cookie直接401且不转发() {
        RefreshTokenGateFilter gate = filter(true, 600);
        MockServerWebExchange exchange = exchange(PATH, null);
        RecordingChain chain = new RecordingChain();

        StepVerifier.create(gate.filter(exchange, chain)).verifyComplete();

        assertFalse(chain.called, "匿名刷新请求不应转发到业务侧");
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        String body = exchange.getResponse().getBodyAsString().block();
        assertTrue(body != null && body.contains("\"code\":401"), "响应体应与 R 结构一致: " + body);
        assertTrue(body.contains("未登录"), "应给出可读提示: " + body);
    }

    @Test
    void 空Cookie同样被拦截() {
        RefreshTokenGateFilter gate = filter(true, 600);
        MockServerWebExchange exchange = exchange(PATH, "   ");
        RecordingChain chain = new RecordingChain();

        StepVerifier.create(gate.filter(exchange, chain)).verifyComplete();

        assertFalse(chain.called);
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void 伪造Cookie不转发到业务侧() {
        RefreshTokenGateFilter gate = filter(true, 600);
        MockServerWebExchange exchange = exchange(PATH, "forged-token");
        RecordingChain chain = new RecordingChain();

        StepVerifier.create(gate.filter(exchange, chain)).verifyComplete();

        assertFalse(chain.called, "验签失败的凭据不应触发跨服务刷新");
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void 合法Cookie正常转发() {
        RefreshTokenGateFilter gate = filter(true, 600);
        MockServerWebExchange exchange = exchange(PATH, VALID_TOKEN);
        RecordingChain chain = new RecordingChain();

        StepVerifier.create(gate.filter(exchange, chain)).verifyComplete();

        assertTrue(chain.called, "带有效凭据的刷新应继续转发");
        assertNull(exchange.getResponse().getStatusCode());
    }

    @Test
    void 非目标路径完全放行() {
        RefreshTokenGateFilter gate = filter(true, 1);
        MockServerWebExchange exchange = exchange("/api/users/me", null);
        RecordingChain chain = new RecordingChain();

        StepVerifier.create(gate.filter(exchange, chain)).verifyComplete();

        assertTrue(chain.called);
        assertNull(exchange.getResponse().getStatusCode());
    }

    @Test
    void 同IP超过每分钟上限后返回429() {
        RefreshTokenGateFilter gate = filter(true, 2);
        RecordingChain chain1 = new RecordingChain();
        RecordingChain chain2 = new RecordingChain();
        RecordingChain chain3 = new RecordingChain();

        MockServerWebExchange e1 = exchange(PATH, VALID_TOKEN);
        MockServerWebExchange e2 = exchange(PATH, VALID_TOKEN);
        MockServerWebExchange e3 = exchange(PATH, VALID_TOKEN);

        StepVerifier.create(gate.filter(e1, chain1)).verifyComplete();
        StepVerifier.create(gate.filter(e2, chain2)).verifyComplete();
        StepVerifier.create(gate.filter(e3, chain3)).verifyComplete();

        assertTrue(chain1.called);
        assertTrue(chain2.called);
        assertFalse(chain3.called, "第 3 次应被限流");
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, e3.getResponse().getStatusCode());
        String body = e3.getResponse().getBodyAsString().block();
        assertTrue(body != null && body.contains("\"code\":429"), "限流响应体: " + body);
    }

    @Test
    void 阈值小于等于0表示不限流() {
        RefreshTokenGateFilter gate = filter(true, 0);
        for (int i = 0; i < 50; i++) {
            RecordingChain chain = new RecordingChain();
            MockServerWebExchange exchange = exchange(PATH, VALID_TOKEN);
            StepVerifier.create(gate.filter(exchange, chain)).verifyComplete();
            assertTrue(chain.called, "第 " + (i + 1) + " 次不应被限流");
        }
    }

    @Test
    void 开关关闭时匿名请求也放行() {
        RefreshTokenGateFilter gate = filter(false, 600);
        MockServerWebExchange exchange = exchange(PATH, null);
        RecordingChain chain = new RecordingChain();

        StepVerifier.create(gate.filter(exchange, chain)).verifyComplete();

        assertTrue(chain.called, "关闭后应完全透传，交由业务侧判断");
    }
}
