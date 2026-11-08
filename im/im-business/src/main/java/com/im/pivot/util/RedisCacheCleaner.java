package com.im.pivot.util;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.stereotype.Component;
import java.util.ArrayList;
import java.util.List;

/**
 * Redis 缓存清理器
 * 由全局开关 {@code im.cache.clean-on-startup} 控制是否在系统启动完成时清理缓存：
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisCacheCleaner {
    // 在线用户相关 Key
    private static final String ONLINE_USERS_SET = "online:users";
    private static final String USER_ONLINE_PREFIX = "user:online:";
    /**
     * 连接计数前缀（结构与 OnlineUserService#connKey 保持一致：user:conn:{username}:{deviceId}）。
     * 启动时必须清理：残留的计数会让 OnlineUserService 写不回 online 标记，
     * 出现「连得上、能发消息，但好友看到离线」的幽灵状态。
     */
    private static final String USER_CONN_PREFIX = "user:conn:";
    private static final String USER_KICK_PREFIX = "user:kick:";
    // 用户 -> 业务节点路由（TTL 仅 120 秒，属于可自愈数据，随重启一并清理避免瞬时错路）
    private static final String NODE_ROUTE_PRIVATE_PREFIX = "im:private:user-node:";
    private static final String NODE_ROUTE_VOICE_PREFIX = "im:voice:user-node:";
    // 世界频道消息 Key
    private static final String WORLD_CHAT_KEY = "world:chat:messages";
    // 直播间元数据（live:room:{roomId}）与各节点观众数（live:viewers:{roomId}）
    private static final String LIVE_ROOM_PREFIX = "live:room:";
    private static final String LIVE_VIEWERS_PREFIX = "live:viewers:";
    // 邮箱验证码相关 Key
    private static final String EMAIL_VERIFY_PREFIX = "email:verify:";
    private static final String EMAIL_DAILY_PREFIX = "email:daily:";
    // 异地登录提醒每日额度 Key（重启后清空全部额度缓存）
    private static final String LOGIN_ALERT_DAILY_PREFIX = "login:alert:daily:";
    // Token 记录 Key（EIM 启动时全部清除，使存量会话失效）
    private static final String EIM_TOKEN_PREFIX = "eim:token:";
    private static final String EIM_REFRESH_PREFIX = "eim:refresh:";
    // 登录失败计数 Key（重启后清除，重置账号锁定状态）
    private static final String LOGIN_FAIL_PREFIX = "login:fail:";
    // 匿名匹配：池 / 排队队列 / 匹配关系 / 存活标记 / 状态与锁
    private static final String ANONYMOUS_MATCH_PREFIX = "im:anonymous:match:";

    /** 全局 Redis 启动清理开关：开发环境 true，生产环境建议 false */
    @Value("${im.cache.clean-on-startup:true}")
    private boolean cleanOnStartup;

    private final RedisTemplate<String, Object> redisTemplate;

    /**
     * 应用启动完成后按全局开关清理Redis缓存
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!cleanOnStartup) {
            log.info("========== Redis 启动清理开关已关闭，跳过缓存清理 ==========");
            return;
        }
        log.info("========== 系统启动完成，清理Redis缓存 ==========");
        cleanRedisCache();
        log.info("========== Redis缓存清理完成 ==========");
    }

    /**
     * 执行清理操作
     */
    private void cleanRedisCache() {
        try {
            // 清理世界频道消息
            cleanWorldChatMessages();
            // 清理直播间元数据与观众数（重启后这些房间/人数都是上一进程的残留）
            cleanLiveCaches();
            // 清理在线用户状态（单个用户key）
            cleanOnlineUserKeys();
            // 清理按设备维度的连接计数（必须与 online 一起清，否则计数残留）
            cleanConnectionCounters();
            // 清理用户踢下线标记
            cleanUserKickKeys();
            // 清理用户 -> 节点路由
            cleanNodeRoutes();
            // 清理在线用户集合
            cleanOnlineUsersSet();
            // 清理邮箱验证码缓存
            cleanEmailVerifyCache();
            // 清理异地登录提醒每日额度
            cleanByPrefix(LOGIN_ALERT_DAILY_PREFIX, "异地登录提醒额度");
            // 清理 EIM Token 缓存
            cleanTokenCaches();
            // 清理登录失败计数缓存
            cleanByPrefix(LOGIN_FAIL_PREFIX, "登录失败计数");
            // 清理匿名匹配全部状态（池 / 队列 / 匹配关系 / 存活标记 / 锁）
            cleanByPrefix(ANONYMOUS_MATCH_PREFIX, "匿名匹配");
        } catch (Exception e) {
            log.error("清理Redis缓存时发生异常: {}", e.getMessage(), e);
        }
    }

    /**
     * 清理世界频道消息列表
     */
    private void cleanWorldChatMessages() {
        try {
            Boolean deleted = redisTemplate.delete(WORLD_CHAT_KEY);
            if (Boolean.TRUE.equals(deleted)) {
                log.info("已清理世界频道消息缓存 [{}]", WORLD_CHAT_KEY);
            } else {
                log.info("世界频道消息缓存 [{}] 不存在，无需清理", WORLD_CHAT_KEY);
            }
        } catch (Exception e) {
            log.error("清理世界频道消息缓存时发生异常: {}", e.getMessage(), e);
        }
    }

    /**
     * 清理直播间元数据与各节点观众数。
     *
     * <p><b>多节点注意：</b>这是按全局前缀清理。单节点/开发环境重启时安全；
     * 多节点生产环境如果只重启其中一个节点，会把其他节点正在进行的直播间也清掉，
     * 因此生产多节点应保持 {@code im.cache.clean-on-startup=false}，
     * 或后续改成只清理本节点/已失效节点拥有的房间。</p>
     */
    private void cleanLiveCaches() {
        cleanByPrefix(LIVE_ROOM_PREFIX, "直播间元数据");
        cleanByPrefix(LIVE_VIEWERS_PREFIX, "直播间观众数");
    }

    /**
     * 清理所有在线用户状态 Key（user:online:*）
     */
    private void cleanOnlineUserKeys() {
        cleanByPrefix(USER_ONLINE_PREFIX, "在线用户状态");
    }

    /**
     * 清理所有连接计数 Key（user:conn:{username}:{deviceId}）
     *
     * <p>必须与 user:online:* 成对清理。只清 online 不清计数的话，
     * 客户端带有效 token 重连时 INCR 出来的计数大于 1，
     * 而只在计数为 1 时才回写 online 的实现——账号会一直卡在离线，直到计数 TTL 自然过期。</p>
     */
    private void cleanConnectionCounters() {
        cleanByPrefix(USER_CONN_PREFIX, "连接计数");
    }

    /**
     * 清理用户 -> 业务节点路由（im:private:user-node:* / im:voice:user-node:*）
     */
    private void cleanNodeRoutes() {
        cleanByPrefix(NODE_ROUTE_PRIVATE_PREFIX, "私聊节点路由");
        cleanByPrefix(NODE_ROUTE_VOICE_PREFIX, "语音节点路由");
    }

    /**
     * 清理所有用户踢下线标记 Key（user:kick:*）
     */
    private void cleanUserKickKeys() {
        cleanByPrefix(USER_KICK_PREFIX, "用户踢下线标记");
    }

    /**
     * 清理在线用户集合
     */
    private void cleanOnlineUsersSet() {
        try {
            Boolean deleted = redisTemplate.delete(ONLINE_USERS_SET);
            if (Boolean.TRUE.equals(deleted)) {
                log.info("已清理在线用户集合缓存 [{}]", ONLINE_USERS_SET);
            } else {
                log.info("在线用户集合缓存 [{}] 不存在，无需清理", ONLINE_USERS_SET);
            }
        } catch (Exception e) {
            log.error("清理在线用户集合缓存时发生异常: {}", e.getMessage(), e);
        }
    }

    /**
     * 清理邮箱验证码相关缓存
     */
    private void cleanEmailVerifyCache() {
        cleanByPrefix(EMAIL_VERIFY_PREFIX, "邮箱验证码");
        cleanByPrefix(EMAIL_DAILY_PREFIX, "邮箱每日计数");
    }

    /**
     * 清理 EIM Token 记录缓存（eim:token:* / eim:refresh:*）
     */
    private void cleanTokenCaches() {
        cleanByPrefix(EIM_TOKEN_PREFIX, "EIM accessToken");
        cleanByPrefix(EIM_REFRESH_PREFIX, "EIM refreshToken");
    }

    /**
     * 按前缀清理 Redis Key（SCAN 游标式）
     */
    private void cleanByPrefix(String prefix, String desc) {
        try {
            long count = scanAndUnlink(prefix);
            if (count > 0) {
                log.info("已清理 {} 个{}缓存 [{}*]", count, desc, prefix);
            } else {
                log.info("{}缓存 [{}*] 不存在，无需清理", desc, prefix);
            }
        } catch (Exception e) {
            log.error("清理{}缓存时发生异常: {}", desc, e.getMessage(), e);
        }
    }

    /** SCAN 每次游标迭代的提示数量，同时是分批 UNLINK 的批量大小 */
    private static final int SCAN_BATCH_SIZE = 5000;

    /**
     * SCAN 游标式按前缀遍历并分批 UNLINK，返回实际删除的 key 数量。
     *
     * <p>不用 {@code keys()}（KEYS 命令）：它是 O(N) 全键空间扫描且阻塞 Redis 单线程，
     * 键空间到千万级时每次调用要数秒（压测残留 4,700 万幂等标记时，12 个前缀
     * 逐次 KEYS 让启动清理拖到分钟级）。SCAN 增量返回、不阻塞；删除用 UNLINK
     * 异步回收内存，大批量清理不会卡住正在处理请求的 Redis。</p>
     */
    private long scanAndUnlink(String prefix) {
        long total = 0;
        List<String> batch = new ArrayList<>(SCAN_BATCH_SIZE);
        try (Cursor<String> cursor = redisTemplate.scan(
                ScanOptions.scanOptions().match(prefix + "*").count(SCAN_BATCH_SIZE).build())) {
            while (cursor.hasNext()) {
                batch.add(cursor.next());
                if (batch.size() >= SCAN_BATCH_SIZE) {
                    total += unlink(batch);
                    batch.clear();
                }
            }
        }
        if (!batch.isEmpty()) {
            total += unlink(batch);
        }
        return total;
    }

    private long unlink(List<String> batch) {
        Long count = redisTemplate.unlink(batch);
        return count == null ? 0 : count;
    }
}