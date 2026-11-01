package com.im.pivot.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.im.pivot.entity.AiRole;
import com.im.pivot.repository.AiRoleRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;

/**
 * AI 角色本地缓存。
 *
 * <p>角色配置是「读多写极少」的静态数据，但每次小助手请求都要拿一次，
 * 直接查库等于给每条建议多加一次 SQL。这里按 {@code roleCode} 缓存整行，
 * 管理端保存后主动失效本节点；多节点之间的差异靠 TTL 收敛（默认 60 秒）。</p>
 *
 * <p>负向结果（查不到）只缓存 10 秒：管理员刚建好角色时，用户下一个请求就能用上，
 * 又不至于让错误 roleCode 反复打库。</p>
 */
@Slf4j
@Service
public class AiRoleRegistry {

    private static final long NEGATIVE_TTL_SECONDS = 10;

    private final AiRoleRepository repository;
    private final Cache<String, Optional<AiRole>> cache;

    /**
     * 构造角色注册表
     */
    public AiRoleRegistry(AiRoleRepository repository,
                          @Value("${ai.role.cache.max-size:200}") long maxSize,
                          @Value("${ai.role.cache.ttl-seconds:60}") long ttlSeconds) {
        this.repository = repository;
        long positiveTtl = Math.max(1, ttlSeconds);
        long negativeTtl = Math.min(positiveTtl, NEGATIVE_TTL_SECONDS);
        this.cache = Caffeine.newBuilder()
                .maximumSize(Math.max(1, maxSize))
                .expireAfter(new com.github.benmanes.caffeine.cache.Expiry<String, Optional<AiRole>>() {
                    /**
                     * 新建缓存项后计算存活时间：命中实体走正向 TTL，空结果走较短的负向 TTL
                     */
                    @Override
                    public long expireAfterCreate(String key, Optional<AiRole> value, long currentTime) {
                        return Duration.ofSeconds(value.isPresent() ? positiveTtl : negativeTtl).toNanos();
                    }

                    /**
                     * 缓存项更新后沿用新建时的 TTL 规则
                     */
                    @Override
                    public long expireAfterUpdate(String key, Optional<AiRole> value,
                                                  long currentTime, long currentDuration) {
                        return expireAfterCreate(key, value, currentTime);
                    }

                    /**
                     * 读取后不续期，保持 TTL 语义
                     */
                    @Override
                    public long expireAfterRead(String key, Optional<AiRole> value,
                                                long currentDuration, long currentTime) {
                        return currentDuration;
                    }
                })
                .build();
    }

    /**
     * 按业务键取「启用中」的角色；停用或不存在返回 empty。
     * 注意此处过滤状态：停用的角色绝不能被调用方拿到，否则停用形同虚设。
     */
    public Optional<AiRole> findEnabled(String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            return Optional.empty();
        }
        try {
            return cache.get(roleCode.trim(), code -> repository.findByRoleCode(code)
                    .filter(role -> Integer.valueOf(AiRole.STATUS_ENABLED).equals(role.getStatus())));
        } catch (Exception e) {
            /**
             * 缓存回源失败不阻断：降级为直接查库，宁可慢一点也不要整条链路不可用
             */
            log.warn("[AI角色] 缓存加载失败 code={}: {}", roleCode, e.getMessage());
            return repository.findByRoleCode(roleCode.trim())
                    .filter(role -> Integer.valueOf(AiRole.STATUS_ENABLED).equals(role.getStatus()));
        }
    }

    /** 管理端保存/启停/删除后调用 */
    public void invalidate(String roleCode) {
        if (roleCode != null) {
            cache.invalidate(roleCode.trim());
        }
    }

    /**
     * 清空全部角色缓存
     */
    public void invalidateAll() {
        cache.invalidateAll();
    }
}
