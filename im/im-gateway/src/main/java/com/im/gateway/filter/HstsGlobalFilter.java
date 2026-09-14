package com.im.gateway.filter;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * HSTS 全局过滤器
 * 为所有 HTTP 响应添加 Strict-Transport-Security 头，
 * 防止 SSL Stripping 降级攻击，强制浏览器仅通过 HTTPS 访问。
 */
@Component
public class HstsGlobalFilter implements GlobalFilter, Ordered {
    // HSTS 头值，设置为 31536000 秒（365 天），并包含子域名
    private static final String HSTS_HEADER_VALUE = "max-age=31536000; includeSubDomains";

    /**
     * 为所有 HTTP 响应添加 Strict-Transport-Security 头
     */
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        exchange.getResponse().getHeaders().add("Strict-Transport-Security", HSTS_HEADER_VALUE);
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return -200;
    }
}