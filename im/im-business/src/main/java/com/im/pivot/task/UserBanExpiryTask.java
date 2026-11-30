package com.im.pivot.task;

import com.im.pivot.service.UserBanService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * 封禁到期定时任务。
 *
 * <p>每日触发 {@link UserBanService#releaseExpiredBans()}，由业务层完成
 * user_ban 记录删除与 users.is_banned 标记复位。</p>
 *
 * <p>这是全局任务：im-business 多实例部署时每个节点都会触发，必须用 Redis 分布式锁
 * 保证同一时刻只有一个节点真正执行，避免重复写库与重复日志。锁带 TTL，
 * 进程崩溃后会自动过期；释放时用 Lua 比对 token，只删自己持有的锁。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserBanExpiryTask {

    private static final String LOCK_KEY = "lock:user-ban-expiry";
    /** 锁的兜底过期时间：任务正常只需几秒，留足余量即可，进程宕机也不会永久占锁 */
    private static final Duration LOCK_TTL = Duration.ofMinutes(10);

    /** 只删除 token 仍属于自己的锁，避免 TTL 过期后误删其他节点新获取的锁 */
    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class);

    private final UserBanService userBanService;
    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 默认每天 00:00 执行，可通过 {@code user-ban.expire-cron} 覆盖。
     */
    @Scheduled(cron = "${user-ban.expire-cron:0 0 0 * * ?}")
    public void releaseExpiredBans() {
        String token = UUID.randomUUID().toString();
        boolean acquired;
        try {
            acquired = Boolean.TRUE.equals(
                    stringRedisTemplate.opsForValue().setIfAbsent(LOCK_KEY, token, LOCK_TTL));
        } catch (Exception e) {
            // Redis 不可用时退化为每节点执行：任务本身幂等，漏执行比重复执行更糟
            log.warn("[封禁到期] 获取分布式锁失败，本节点直接执行: {}", e.getMessage());
            userBanService.releaseExpiredBans();
            return;
        }

        if (!acquired) {
            log.info("[封禁到期] 其他节点正在执行，本节点跳过");
            return;
        }

        try {
            userBanService.releaseExpiredBans();
        } finally {
            try {
                stringRedisTemplate.execute(RELEASE_SCRIPT, List.of(LOCK_KEY), token);
            } catch (Exception e) {
                log.warn("[封禁到期] 释放分布式锁失败，等待 TTL 自动过期: {}", e.getMessage());
            }
        }
    }
}
