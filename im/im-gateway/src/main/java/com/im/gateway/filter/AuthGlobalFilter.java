package com.im.gateway.filter;

import com.im.common.jwt.JwtVerifier;
import com.im.gateway.util.ClientIpUtil;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import java.util.Set;

/**
 * 认证全局过滤器
 * HTTP 与 WebSocket 在网关入口一次性完成鉴权：本地 HS512 验签，不依赖 im-auth 服务。
 * 校验通过后向下游注入 X-Username；im-auth 只负责令牌签发与密钥托管。
 */
@Component
public class AuthGlobalFilter implements GlobalFilter, Ordered {
    private final JwtVerifier jwtVerifier;

    public AuthGlobalFilter(JwtVerifier jwtVerifier) {
        this.jwtVerifier = jwtVerifier;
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
            // 扫码登录：创建/轮询/取消发生在 PC 尚未持有凭证的阶段，
            // 安全性由「一次性票据 + 独立 pollSecret」保证（二维码里只放 ticketId）
            "/api/auth/qr/create",
            "/api/auth/qr/poll",
            "/api/auth/qr/cancel",
            "/api/auth/email/",
            "/api/captcha/",
            "/api/admin/users/login",
            "/api/download",
            "/api/public/",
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
                    // 剥离外部伪造的用户身份头：X-Username 只能由本过滤器验签成功后注入。
                    // 若不剥离，白名单路径或 Sentinel 参数规则可能信任客户端自带的值，
                    // 造成身份伪造 / 按用户限流被绕过。
                    headers.remove("X-Username");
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
            return validateAndForward(exchange, chain, token);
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
        return validateAndForward(exchange, chain, authHeader.substring(7).trim());
    }

    /**
     * 本地验签并转发请求
     * HS512 验签为纯 CPU 计算（微秒级），不产生网络调用与额外连接。
     */
    private Mono<Void> validateAndForward(ServerWebExchange exchange,
                                           GatewayFilterChain chain,
                                           String token) {
        String username = jwtVerifier.verify(token);
        if (username == null || username.isEmpty()) {
            return unauthorized(exchange);
        }
        ServerWebExchange mutated = exchange.mutate()
                .request(r -> r.header("X-Username", username))
                .build();
        return chain.filter(mutated);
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
