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
import reactor.core.scheduler.Schedulers;

/**
 * IP 黑名单全局过滤器
 * 每个请求解析客户端真实 IP 后校验 Redis 缓存键（{@code ip:blacklist:{ip}}），
 * 键存在即命中黑名单，返回 403。黑名单键无 TTL，直到进程重启或经管理接口删除。
 * 缓存由 im-business 维护（启动分批加载、新增写入、删除即时失效）。
 * order 小于认证过滤器（-100），保证对包括白名单在内的所有请求先做黑名单校验。
 */
@Component
public class IpBlacklistGlobalFilter implements GlobalFilter, Ordered {
    private static final Logger log = LoggerFactory.getLogger(IpBlacklistGlobalFilter.class);

    /** Redis 缓存键统一前缀（与 im-business IpBlacklistService 约定一致） */
    private static final String IP_KEY_PREFIX = "ip:blacklist:";

    private final StringRedisTemplate redisTemplate;

    public IpBlacklistGlobalFilter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String clientIp = ClientIpUtil.resolveClientIp(exchange);
        if (clientIp == null || clientIp.isBlank()) {
            return chain.filter(exchange);
        }
        String key = IP_KEY_PREFIX + clientIp;
        // 同步 Redis 阻塞调用切换到 boundedElastic 线程，避免阻塞网关 Reactor eventloop 线程
        return Mono.fromCallable(() -> Boolean.TRUE.equals(redisTemplate.hasKey(key)))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(blocked -> blocked ? forbidden(exchange) : chain.filter(exchange))
                // Redis 故障时放行（fail-open），保证网关主链路可用性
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