package com.im.gateway.filter;

import com.im.common.jwt.JwtVerifier;
import com.im.gateway.util.ClientIpUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 刷新令牌入口闸门。
 *
 * <p>背景：{@code POST /api/auth/refreshToken} 靠 HttpOnly Cookie 鉴权，
 * 无凭据时业务侧会抛 {@code UnauthorizedException("缺少 refreshToken")} 并记一条认证失败日志。
 * 于是「任何访客打开登录页」或「任何人循环 POST 这个地址」都等于零成本刷日志 + 刷转发，
 * 不需要登录、不需要验证码，CPU 与磁盘都白给。</p>
 *
 * <p>本过滤器在网关入口做三件事：</p>
 * <ol>
 *   <li><b>无 Cookie 就地 401</b>：不转发到 im-business，不产生异常栈、不写日志。
 *       语义与业务侧完全一致（客户端只知道「没登录」），成本从「跨进程 + 异常 + 日志」
 *       降到「一次内存判断 + 一个响应」。</li>
 *   <li><b>Cookie 签名不符就地 401</b>：refreshToken 与 accessToken 同一把 HS512 密钥签发，
 *       网关本地验签只需微秒级 CPU。伪造/过期 Cookie 不再被转发——否则攻击者随便塞个
 *       假 Cookie 就能逼业务侧跨服务调 im-auth 走一遍完整刷新流程。</li>
 *   <li><b>按 IP 限流</b>：签名合法但被疯狂重放的请求，每次都要 Feign 调 im-auth 验签、
 *       轮换 Token、写 Redis，是真正的放大点。限流让它最多每分钟 N 次，超限 429。</li>
 * </ol>
 *
 * <p>阈值按 IP 而非全局：同公司/同运营商出口共用公网 IP 是常态，
 * 默认值取"远高于正常使用、远低于刷量"的区间，宁可漏也不要误伤登录态。</p>
 */
@Component
public class RefreshTokenGateFilter implements GlobalFilter, Ordered {

    /** 只拦这一个端点，其余请求零开销放行 */
    static final String TARGET_PATH = "/api/auth/refreshToken";

    /** 与 im-business TokenCookieUtil.REFRESH_TOKEN_COOKIE 保持一致 */
    static final String COOKIE_NAME = "refreshToken";

    /** 固定窗口长度；固定窗口比滑动窗口省内存，限流精度对刷量场景足够 */
    private static final long WINDOW_MS = 60_000L;

    /** 每处理这么多次请求清理一次过期窗口，避免打点 IP 无限累积 */
    private static final int PURGE_EVERY = 512;

    private final boolean enabled;

    /** 同一 IP 每分钟允许的刷新尝试次数（含非法凭据），<=0 表示不限 */
    private final int perMinute;

    private final JwtVerifier jwtVerifier;

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final AtomicInteger purgeTick = new AtomicInteger();

    public RefreshTokenGateFilter(
            @Value("${gateway.refresh-token-gate.enabled:true}") boolean enabled,
            @Value("${gateway.refresh-token-gate.per-minute:600}") int perMinute,
            JwtVerifier jwtVerifier) {
        this.enabled = enabled;
        this.perMinute = perMinute;
        this.jwtVerifier = jwtVerifier;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!enabled || !TARGET_PATH.equals(exchange.getRequest().getURI().getPath())) {
            return chain.filter(exchange);
        }

        HttpCookie cookie = exchange.getRequest().getCookies().getFirst(COOKIE_NAME);
        String refreshToken = cookie == null ? null : cookie.getValue();

        // 没有凭据 = 匿名访客，直接拒绝：不转发、不记日志、不验签
        if (refreshToken == null || refreshToken.isBlank()) {
            return reject(exchange, HttpStatus.UNAUTHORIZED, "未登录或登录状态已失效");
        }

        // 签名不符 / 已过期：同样不转发，避免被拿来放大跨服务调用
        if (jwtVerifier.verify(refreshToken) == null) {
            return reject(exchange, HttpStatus.UNAUTHORIZED, "登录状态已失效，请重新登录");
        }

        if (perMinute > 0) {
            String ip = ClientIpUtil.resolveClientIp(exchange);
            if (!allow(ip)) {
                return reject(exchange, HttpStatus.TOO_MANY_REQUESTS, "刷新过于频繁，请稍后再试");
            }
        }

        return chain.filter(exchange);
    }

    /**
     * 固定窗口计数：同一 IP 在一个窗口内累加，超过阈值即拒绝。
     */
    private boolean allow(String ip) {
        long now = System.currentTimeMillis();
        Window window = windows.compute(ip, (key, current) -> {
            if (current == null || now - current.start >= WINDOW_MS) {
                return new Window(now);
            }
            current.count++;
            return current;
        });

        // 顺带清理过期窗口（低频、O(n)，摊薄到每 PURGE_EVERY 次请求）
        if (purgeTick.incrementAndGet() % PURGE_EVERY == 0) {
            windows.entrySet().removeIf(e -> now - e.getValue().start >= WINDOW_MS);
        }

        return window.count <= perMinute;
    }

    /**
     * 就地返回 JSON：结构与 im-business 的 R 一致，前端无需区分来源。
     */
    private Mono<Void> reject(ServerWebExchange exchange, HttpStatus status, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"code\":" + status.value()
                + ",\"message\":\"" + message + "\""
                + ",\"timestamp\":" + System.currentTimeMillis() + "}";
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        // 黑名单(-200) 与认证(-100) 之后执行：本过滤器只兜刷新端点，两者都白名单直通
        return -95;
    }

    /** 单 IP 的固定窗口计数 */
    private static final class Window {
        private final long start;
        private int count = 1;

        private Window(long start) {
            this.start = start;
        }
    }
}
