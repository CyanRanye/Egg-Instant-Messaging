package com.im.gateway.filter;

import com.im.gateway.util.ClientIpUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * IP 黑名单全局过滤器
 * 每个请求解析客户端真实 IP 后校验黑名单：键 {@code ip:blacklist:{ip}} 存在即命中，返回 403。
 * 黑名单键无 TTL，直到进程重启或经管理接口删除；数据由 im-business 维护
 * （启动分批加载、新增写入、删除即时失效）
 */
@Component
public class IpBlacklistGlobalFilter implements GlobalFilter, Ordered {
    private static final Logger log = LoggerFactory.getLogger(IpBlacklistGlobalFilter.class);

    /** Redis 缓存键统一前缀（与 im-business IpBlacklistService 约定一致） */
    private static final String IP_KEY_PREFIX = "ip:blacklist:";

    private final StringRedisTemplate redisTemplate;
    private final IpBlacklistCache cache;

    public IpBlacklistGlobalFilter(StringRedisTemplate redisTemplate, IpBlacklistCache cache) {
        this.redisTemplate = redisTemplate;
        this.cache = cache;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String clientIp = ClientIpUtil.resolveClientIp(exchange);
        if (clientIp == null || clientIp.isBlank()) {
            return chain.filter(exchange);
        }

        String key = IP_KEY_PREFIX + clientIp;
        // 缓存命中直接判定；未命中时由缓存层在专用线程池里回源，并合并同一 IP 的并发查询
        return Mono.fromFuture(cache.isBlocked(clientIp, () -> Boolean.TRUE.equals(redisTemplate.hasKey(key))))
                .flatMap(blocked -> blocked ? forbidden(exchange) : chain.filter(exchange))
                // Redis 故障时放行（fail-open），异常条目不会被缓存，下次请求自动重试
                .onErrorResume(e -> {
                    log.warn("[IP黑名单] Redis 校验异常，已放行请求: {}", e.getMessage());
                    return chain.filter(exchange);
                });
    }

    /**
     * 命中黑名单，返回 403
     */
    private Mono<Void> forbidden(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
        return exchange.getResponse().setComplete();
    }

    @Override
    public int getOrder() {
        // 需先于 AuthGlobalFilter（-100）执行
        return -200;
    }
}
