package com.im.pivot.service;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * IP 黑名单进程内缓存。
 *
 * 可调参数（均有默认值，Nacos 不配置也能启动）：
 * ip-blacklist.cache-ttl-seconds   缓存 TTL，默认 30（封禁生效的最大延迟）
 * ip-blacklist.cache-max-size     缓存条目上限，默认 50000
 * ip-blacklist.loader-threads     回源线程池大小，默认 8
 */
@Component
public class IpBlacklistCache {

    private static final Logger log = LoggerFactory.getLogger(IpBlacklistCache.class);

    /** 与网关 IpBlacklistGlobalFilter 使用同一份 Redis 数据 */
    public static final String IP_KEY_PREFIX = "ip:blacklist:";

    private final StringRedisTemplate redisTemplate;
    private final LoadingCache<String, Boolean> cache;
    private final ExecutorService loaderPool;

    /**
     * 构造黑名单校验缓存
     */
    public IpBlacklistCache(
            StringRedisTemplate redisTemplate,
            @Value("${ip-blacklist.cache-ttl-seconds:30}") long ttlSeconds,
            @Value("${ip-blacklist.cache-max-size:50000}") long maxSize,
            @Value("${ip-blacklist.loader-threads:8}") int loaderThreads) {
        this.redisTemplate = redisTemplate;
        this.loaderPool = Executors.newFixedThreadPool(Math.max(1, loaderThreads), r -> {
            Thread t = new Thread(r, "ip-bl-loader");
            t.setDaemon(true);
            return t;
        });
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(Math.max(1, ttlSeconds)))
                .maximumSize(maxSize)
                .build(this::loadFromRedis);
        log.info("[IP黑名单] 握手校验缓存已启用: ttl={}s, maxSize={}, loaderThreads={}",
                ttlSeconds, maxSize, loaderThreads);
    }

    /**
     * 判断 IP 是否在黑名单中。
     *
     * @return true = 封禁（拒绝握手）；false = 放行（含 Redis 异常时的 fail-open）
     */
    public boolean isBlocked(String ip) {
        if (ip == null || ip.isBlank()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(cache.get(ip));
        } catch (Exception e) {
            /**
             * 回源失败：fail-open 放行；Caffeine 不会缓存 loader 抛出的结果，下次自动重试
             */
            log.warn("[IP黑名单] Redis 校验异常，已放行握手: ip={}, error={}", ip, e.getMessage());
            cache.invalidate(ip);
            return false;
        }
    }

    /** 手动失效某个 IP 的缓存条目（管理端即时封禁/解封时调用）。 */
    public void invalidate(String ip) {
        cache.invalidate(ip);
    }

    /** 清空全部缓存条目。 */
    public void invalidateAll() {
        cache.invalidateAll();
    }

    /** 当前缓存统计（命中率、回源次数），供监控接口透出。 */
    public String stats() {
        var c = cache.stats();
        return String.format("hitRate=%.2f, hits=%d, misses=%d, loads=%d, size=%d",
                c.hitRate(), c.hitCount(), c.missCount(), c.loadCount(), cache.estimatedSize());
    }

    /**
     * 从 Redis 加载黑名单 IP
     */
    private Boolean loadFromRedis(String ip) {
        /**
         * 阻塞的 Redis 调用放到专用线程池，避免占用 Tomcat worker
         */
        try {
            return Boolean.TRUE.equals(loaderPool.submit(
                    () -> redisTemplate.hasKey(IP_KEY_PREFIX + ip)).get(5, TimeUnit.SECONDS));
        } catch (Exception e) {
            throw new IllegalStateException("IP 黑名单回源失败: " + e.getMessage(), e);
        }
    }

    /**
     * 关闭缓存加载线程池
     */
    @PreDestroy
    public void shutdown() {
        loaderPool.shutdownNow();
    }
}
