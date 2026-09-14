package com.im.pivot.util;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;
import java.util.Set;

/**
 * Redis 缓存清理器
 * 在系统启动完成和关闭时，清理Redis中的所有缓存数据
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisCacheCleaner {
    // 在线用户相关 Key
    private static final String ONLINE_USERS_SET = "online:users";
    private static final String USER_ONLINE_PREFIX = "user:online:";
    private static final String USER_KICK_PREFIX = "user:kick:";
    // 世界频道消息 Key
    private static final String WORLD_CHAT_KEY = "world:chat:messages";
    // 邮箱验证码相关 Key
    private static final String EMAIL_VERIFY_PREFIX = "email:verify:";
    private static final String EMAIL_DAILY_PREFIX = "email:daily:";
    // Token 记录 Key（EIM 启动时全部清除，使存量会话失效；EC 已独立，不再清理 EC 的 ec:token:*）
    private static final String EIM_TOKEN_PREFIX = "eim:token:";
    private static final String EIM_REFRESH_PREFIX = "eim:refresh:";
    // 登录失败计数 Key（重启后清除，重置账号锁定状态）
    private static final String LOGIN_FAIL_PREFIX = "login:fail:";
    private final RedisTemplate<String, Object> redisTemplate;

    /**
     * 应用启动完成后清理Redis缓存
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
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
            // 清理在线用户状态（单个用户key）
            cleanOnlineUserKeys();
            // 清理用户踢下线标记
            cleanUserKickKeys();
            // 清理在线用户集合
            cleanOnlineUsersSet();
            // 清理邮箱验证码缓存
            cleanEmailVerifyCache();
            // 清理 EIM/EC Token 缓存
            cleanTokenCaches();
            // 清理登录失败计数缓存
            cleanByPrefix(LOGIN_FAIL_PREFIX, "登录失败计数");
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
     * 清理所有在线用户状态 Key（user:online:*）
     */
    private void cleanOnlineUserKeys() {
        try {
            Set<String> keys = redisTemplate.keys(USER_ONLINE_PREFIX + "*");
            if (keys != null && !keys.isEmpty()) {
                Long count = redisTemplate.delete(keys);
                log.info("已清理 {} 个在线用户状态缓存 [{}*]", count, USER_ONLINE_PREFIX);
            } else {
                log.info("在线用户状态缓存 [{}*] 不存在，无需清理", USER_ONLINE_PREFIX);
            }
        } catch (Exception e) {
            log.error("清理在线用户状态缓存时发生异常: {}", e.getMessage(), e);
        }
    }

    /**
     * 清理所有用户踢下线标记 Key（user:kick:*）
     */
    private void cleanUserKickKeys() {
        try {
            Set<String> keys = redisTemplate.keys(USER_KICK_PREFIX + "*");
            if (keys != null && !keys.isEmpty()) {
                Long count = redisTemplate.delete(keys);
                log.info("已清理 {} 个用户踢下线标记缓存 [{}*]", count, USER_KICK_PREFIX);
            } else {
                log.info("用户踢下线标记缓存 [{}*] 不存在，无需清理", USER_KICK_PREFIX);
            }
        } catch (Exception e) {
            log.error("清理用户踢下线标记缓存时发生异常: {}", e.getMessage(), e);
        }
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
     * 清理 EIM/EC Token 记录缓存（eim:token:* / eim:refresh:* / ec:token:* / ec:refresh:*）
     */
    private void cleanTokenCaches() {
        cleanByPrefix(EIM_TOKEN_PREFIX, "EIM accessToken");
        cleanByPrefix(EIM_REFRESH_PREFIX, "EIM refreshToken");
    }

    /**
     * 按前缀清理 Redis Key
     */
    private void cleanByPrefix(String prefix, String desc) {
        try {
            Set<String> keys = redisTemplate.keys(prefix + "*");
            if (keys != null && !keys.isEmpty()) {
                Long count = redisTemplate.delete(keys);
                log.info("已清理 {} 个{}缓存 [{}*]", count, desc, prefix);
            } else {
                log.info("{}缓存 [{}*] 不存在，无需清理", desc, prefix);
            }
        } catch (Exception e) {
            log.error("清理{}缓存时发生异常: {}", desc, e.getMessage(), e);
        }
    }
}