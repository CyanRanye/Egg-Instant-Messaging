package com.im.gateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HstsGlobalFilter 单元测试：验证为所有响应注入 Strict-Transport-Security 头，且执行顺序为 -200。
 */
class HstsGlobalFilterTest {

    private final HstsGlobalFilter filter = new HstsGlobalFilter();

    @Test
    void shouldAddHstsHeaderAndContinueChain() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/x"));
        boolean[] chainCalled = {false};

        GatewayFilterChain chain = e -> {
            chainCalled[0] = true;
            return Mono.empty();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertTrue(chainCalled[0], "应继续向下游转发");
        assertEquals("max-age=31536000; includeSubDomains",
                exchange.getResponse().getHeaders().getFirst("Strict-Transport-Security"));
    }

    @Test
    void shouldHaveLowestOrder() {
        assertEquals(-200, filter.getOrder(), "HSTS 应先于认证过滤器（-100）执行");
    }
}