package com.im.gateway.filter;

import com.im.gateway.util.ClientIpUtil;
import org.springframework.cloud.client.loadbalancer.reactive.ReactorLoadBalancerExchangeFilterFunction;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import java.util.Map;
import java.util.Set;

/**
 * 认证全局过滤器
 */
@Component
public class AuthGlobalFilter implements GlobalFilter, Ordered {
    private final WebClient webClient;

    public AuthGlobalFilter(ReactorLoadBalancerExchangeFilterFunction lbFunction) {
        this(WebClient.builder()
                .baseUrl("http://im-auth")
                .filter(lbFunction)
                .build());
    }

    /**
     * 包级构造函数：允许测试注入自定义 WebClient（避免真实网络调用）。
     * 生产默认走 {@link #AuthGlobalFilter(ReactorLoadBalancerExchangeFilterFunction)}。
     */
    AuthGlobalFilter(WebClient webClient) {
        this.webClient = webClient;
    }
    // 白名单路径（前缀匹配）
    private static final Set<String> EXCLUDE_PATHS = Set.of(
            "/api/users/login",
            "/api/users/verifyCredentials",
            "/api/users/checkLogin",
            "/api/users/forceLogin",
            "/api/users/check-ban",
            "/api/auth/refreshToken",
            "/api/auth/logout",
            "/api/auth/email/",
            "/api/crypto/publicKey",
            "/api/pw/users/adminLogin",
            "/api/download",
            "/uploads/"
    );

    // 精确匹配白名单路径
    private static final Set<String> EXACT_PATHS = Set.of(
            "/api/users/register"
    );

    private static final Set<String> WS_PREFIXES = Set.of("/ws/", "/wss/");

    /**
     * 认证全局过滤器
     */
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();

        // 解析并透传客户端真实 IP，供下游服务展示 IP 属地
        String clientIp = ClientIpUtil.resolveClientIp(exchange);
        ServerWebExchange mutated = exchange.mutate()
                .request(r -> r.headers(headers -> {
                    headers.set("X-Real-IP", clientIp);
                    // 剥离外部伪造的内部共享密钥头：im-auth 的 token 签发端点仅信任
                    // 服务间直连（Feign 不经网关）携带的 X-Internal-Secret，
                    // 网关必须阻止外部请求透传该头，防止伪造调用方。
                    headers.remove("X-Internal-Secret");
                }))
                .build();

        if (isExcluded(path)) {
            return chain.filter(mutated);
        }

        if (isWebSocket(path)) {
            return handleWebSocketAuth(mutated, chain);
        }

        return handleHttpAuth(mutated, chain);
    }

    /**
     * 判断路径是否在白名单中
     */
    private boolean isExcluded(String path) {
        // 精确匹配优先（覆盖根路径接口，如注册 POST /api/users）
        if (EXACT_PATHS.contains(path)) {
            return true;
        }
        return EXCLUDE_PATHS.stream().anyMatch(path::startsWith);
    }

    /**
     * 判断路径是否为 WebSocket 连接
     */
    private boolean isWebSocket(String path) {
        return WS_PREFIXES.stream().anyMatch(path::startsWith);
    }

    /**
     * 处理 WebSocket 连接认证
     */
    private Mono<Void> handleWebSocketAuth(ServerWebExchange exchange, GatewayFilterChain chain) {
        String token = exchange.getRequest().getQueryParams().getFirst("token");
        if (token != null) {
            return validateAndForward(exchange, chain, "Bearer " + token);
        }
        return unauthorized(exchange);
    }

    /**
     * 处理 HTTP 请求认证
     */
    private Mono<Void> handleHttpAuth(ServerWebExchange exchange, GatewayFilterChain chain) {
        String authHeader = exchange.getRequest().getHeaders().getFirst("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return unauthorized(exchange);
        }
        return validateAndForward(exchange, chain, authHeader);
    }

    /**
     * 验证并转发请求
     */
    private Mono<Void> validateAndForward(ServerWebExchange exchange,
                                           GatewayFilterChain chain,
                                           String authHeader) {
        return webClient.post()
                .uri("/api/auth/validate")
                .header("Authorization", authHeader)
                .retrieve()
                .bodyToMono(Map.class)
                .flatMap(response -> {
                    // im-auth 返回 R 结构 {code, message, data, timestamp}，username 在 data 中
                    Object data = response.get("data");
                    Object username = data instanceof Map ? ((Map<?, ?>) data).get("username") : null;
                    if (username != null) {
                        ServerWebExchange mutated = exchange.mutate()
                                .request(r -> r.header("X-Username", username.toString()))
                                .build();
                        return chain.filter(mutated);
                    }
                    return unauthorized(exchange);
                })
                .onErrorResume(e -> unauthorized(exchange));
    }

    /**
     * 处理未授权请求
     */
    private Mono<Void> unauthorized(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        return exchange.getResponse().setComplete();
    }

    @Override
    public int getOrder() {
        return -100;
    }
}