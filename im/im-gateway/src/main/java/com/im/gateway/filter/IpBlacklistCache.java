package com.im.gateway.filter;

import com.github.benmanes.caffeine.cache.AsyncCache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * IP 黑名单本地缓存。
 *
 * <p>黑名单校验位于网关最外层（order -200），对**每个请求**生效。若每次都查 Redis，
 * 在几万连接握手或高 QPS 下会变成「每请求一次网络往返 + 一次线程切换」，是网关最先
 * 吃满的一处开销。</p>
 *
 * <p>这里做两件事：</p>
 * <ul>
 *   <li><b>正负结果都缓存</b>：放行的 IP 也缓存，命中后完全不碰 Redis；黑名单 IP 同样
 *       缓存，避免被封的 IP 反复打 Redis</li>
 *   <li><b>并发未命中合并</b>：用 {@link AsyncCache} 的 key 级加载，同一 IP 的并发
 *       未命中只会发起一次 Redis 查询，握手风暴下不会形成击穿</li>
 * </ul>
 *
 * <p>代价是黑名单生效存在最长 {@code gateway.ip-blacklist.cache-ttl-seconds} 的延迟
 * （默认 30 秒）。这个窗口与「Redis 故障时 fail-open 放行」的既有策略是同一量级，
 * 按需可调小。</p>
 */
@Component
public class IpBlacklistCache {

    private static final Logger log = LoggerFactory.getLogger(IpBlacklistCache.class);

    private final AsyncCache<String, Boolean> cache;
    private final ExecutorService loaderPool;
    private final long ttlSeconds;
    private final AtomicLong loadCount = new AtomicLong();
    private final AtomicLong hitCount = new AtomicLong();

    public IpBlacklistCache(
            @Value("${gateway.ip-blacklist.cache-ttl-seconds:30}") long ttlSeconds,
            @Value("${gateway.ip-blacklist.cache-max-size:50000}") long maxSize,
            @Value("${gateway.ip-blacklist.loader-threads:8}") int loaderThreads) {
        this.ttlSeconds = ttlSeconds;
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(ttlSeconds))
                .maximumSize(maxSize)
                .buildAsync();
        // 专用线程池承载阻塞的 Redis 调用，不占用 Reactor 事件循环，也不挤占 boundedElastic
        this.loaderPool = Executors.newFixedThreadPool(loaderThreads, r -> {
            Thread t = new Thread(r, "ip-blacklist-loader");
            t.setDaemon(true);
            return t;
        });
        log.info("IP 黑名单本地缓存已启用: ttl={}s, maxSize={}, loaderThreads={}",
                ttlSeconds, maxSize, loaderThreads);
    }

    /**
     * 查询某个 IP 是否被封禁。
     *
     * @param ip     客户端 IP
     * @param loader 缓存未命中时的回源逻辑（通常是查 Redis），在专用线程池执行
     * @return 是否封禁；loader 抛异常时该 future 异常完成，且对应条目不会被缓存（下次重试）
     */
    public CompletableFuture<Boolean> isBlocked(String ip, Supplier<Boolean> loader) {
        // 命中统计只用于观测，不参与逻辑
        Boolean cached = cache.synchronous().getIfPresent(ip);
        if (cached != null) {
            hitCount.incrementAndGet();
            return CompletableFuture.completedFuture(cached);
        }
        loadCount.incrementAndGet();
        CompletableFuture<Boolean> future = cache.get(ip,
                (key, executor) -> CompletableFuture.supplyAsync(loader, loaderPool));
        // 回源失败（Redis 异常）时立即摘掉条目，避免失败的 future 被缓存 TTL 期间一直复用。
        // Caffeine 对异常条目的清理是异步的，这里显式失效，保证下一次请求一定重新回源。
        return future.whenComplete((blocked, error) -> {
            if (error != null) {
                cache.synchronous().invalidate(ip);
            }
        });
    }

    /** 缓存条目数（观测用） */
    public long estimatedSize() {
        return cache.synchronous().estimatedSize();
    }

    /** 回源次数 / 命中次数（观测用） */
    public long loadCount() {
        return loadCount.get();
    }

    public long hitCount() {
        return hitCount.get();
    }

    public long ttlSeconds() {
        return ttlSeconds;
    }

    /** 清空缓存，用于运维侧强制刷新（例如刚封禁某个 IP 后希望立即生效） */
    public void invalidateAll() {
        cache.synchronous().invalidateAll();
    }

    @PreDestroy
    void shutdown() {
        loaderPool.shutdownNow();
    }
}
