package com.im.pivot.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * 好友关系本地缓存。
 *
 * 私聊消息热路径若每条消息都执行 3 次 exists 查询（发送方、接收方、好友关系），开销过大。
 * 发送方已通过 JWT 认证，接收方存在性合并进好友关系查询；
 * 结果按 (from,to) 缓存，好友添加/删除/拉黑时主动失效，避免每条消息打 DB。
 *
 * 正向结果缓存 60 秒；负向结果只缓存 30 秒，
 * 这样新加好友/删除好友在其他节点最多 60 秒内生效，不会因为缓存卡太久。
 */
@Slf4j
@Service
public class ContactRelationCache {

    private static final long NEGATIVE_TTL_SECONDS = 30;

    private final UserRepository userRepository;
    private final UserContactRepository userContactRepository;
    private final Cache<RelationKey, Boolean> cache;

    /**
     * 构造好友关系缓存
     */
    public ContactRelationCache(
            UserRepository userRepository,
            UserContactRepository userContactRepository,
            @Value("${contact.cache.max-size:200000}") long maxSize,
            @Value("${contact.cache.ttl-seconds:60}") long ttlSeconds) {
        this.userRepository = userRepository;
        this.userContactRepository = userContactRepository;
        long positiveTtlNanos = Duration.ofSeconds(Math.max(1, ttlSeconds)).toNanos();
        long negativeTtlNanos = Duration.ofSeconds(
                Math.min(Math.max(1, ttlSeconds), NEGATIVE_TTL_SECONDS)).toNanos();

        this.cache = Caffeine.newBuilder()
                .maximumSize(Math.max(1, maxSize))
                .expireAfter(new Expiry<RelationKey, Boolean>() {
                    /**
                     * 新建缓存项后计算存活时间：好友关系走正向 TTL，非好友走较短的负向 TTL
                     */
                    @Override
                    public long expireAfterCreate(RelationKey key, Boolean value, long currentTime) {
                        return Boolean.TRUE.equals(value) ? positiveTtlNanos : negativeTtlNanos;
                    }

                    /**
                     * 缓存项更新后沿用新建时的 TTL 规则
                     */
                    @Override
                    public long expireAfterUpdate(RelationKey key, Boolean value,
                                                 long currentTime, long currentDuration) {
                        return expireAfterCreate(key, value, currentTime);
                    }

                    /**
                     * 读取后不续期，保持 TTL 语义
                     */
                    @Override
                    public long expireAfterRead(RelationKey key, Boolean value,
                                                long currentDuration, long currentTime) {
                        return currentDuration;
                    }
                })
                .build();
    }

    /**
     * 判断 from 是否可以把 to 作为好友发消息。
     * 缓存命中时零 SQL；未命中时只查接收方存在性 + 好友关系（2 次），不查发送方。
     */
    public boolean isContact(String from, String to) {
        if (from == null || to == null || from.isBlank() || to.isBlank() || from.equals(to)) {
            return false;
        }
        try {
            return cache.get(new RelationKey(from, to), key ->
                    userRepository.existsByUsername(key.to())
                            && userContactRepository.existsByUsernameAndContactUsername(key.from(), key.to()));
        } catch (Exception e) {
            log.warn("好友关系缓存加载失败: from={}, to={}, error={}", from, to, e.getMessage());
            return false;
        }
    }

    /** 好友添加/删除/拉黑时调用，双向失效 */
    public void invalidate(String user1, String user2) {
        if (user1 == null || user2 == null) {
            return;
        }
        cache.invalidate(new RelationKey(user1, user2));
        cache.invalidate(new RelationKey(user2, user1));
    }

    /**
     * 清空全部好友关系缓存
     */
    public void invalidateAll() {
        cache.invalidateAll();
    }

    /**
     * 好友关系缓存键（from → to）
     */
    private record RelationKey(String from, String to) {
    }
}
