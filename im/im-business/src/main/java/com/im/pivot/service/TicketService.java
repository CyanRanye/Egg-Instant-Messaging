package com.im.pivot.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 令牌授权服务
 * EIM 用户登录后主动生成 8 位临时令牌（4 位数字 + 4 位大小写字母，排列随机），
 * 同步写入共享 Redis（key: eim-ticket:8位令牌，value: eimUserId:生成时间戳，TTL 30 秒）。
 * EC 侧输入令牌后原子消费（Lua GET+DEL，防并发双花），校验通过后绑定或登录。
 *
 *   令牌 30 秒短效 + 一次性（消费即销毁），降低泄露窗口
 *   Lua 脚本原子消费，杜绝并发下同一令牌被验证多次
 *   同一 EIM 用户同时只允许 1 个活跃令牌，再次生成自动作废旧令牌
 *   校验失败按 IP 限流（Redis INCR），防暴力盲扫 8 位组合
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TicketService {

    /** 令牌 key 前缀：eim-ticket:&lt;8位令牌&gt; → &lt;eimUserId&gt;:&lt;生成时间戳&gt; */
    public static final String TICKET_PREFIX = "eim-ticket:";

    /** 用户活跃令牌映射：eim-ticket:user:&lt;eimUserId&gt; → &lt;8位令牌&gt;（保证单活跃） */
    private static final String USER_TICKET_PREFIX = "eim-ticket:user:";

    /** 校验失败限流：eim-ticket:fail:&lt;ip&gt; → 失败次数 */
    private static final String FAIL_PREFIX = "eim-ticket:fail:";

    /** 令牌有效期（秒） */
    private static final long TICKET_TTL_SECONDS = 30L;

    /** 限流窗口（秒） */
    private static final long FAIL_WINDOW_SECONDS = 60L;

    /** 限流窗口内允许的最大失败次数 */
    private static final long FAIL_MAX_ATTEMPTS = 5L;

    // 令牌随机数生成器
    private static final String DIGITS = "0123456789";
    private static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    /**
     * 原子消费脚本：GET + DEL（单线程 Lua 保证原子性，兼容所有 Redis 版本，
     * 替代 Redis 6.2+ 的 GETDEL 命令）。存在即取回并删除，删除成功才算验证通过。
     */
    private static final DefaultRedisScript<String> CONSUME_SCRIPT = new DefaultRedisScript<>(
            "local v = redis.call('GET', KEYS[1]) "
                    + "if v then redis.call('DEL', KEYS[1]) end "
                    + "return v",
            String.class);

    private final RedisTemplate<String, Object> redisTemplate;

    /**
     * 生成 8 位令牌并写入 Redis
     *
     * @param eimUserId 当前登录的 EIM 用户 ID
     * @return 8 位令牌（仅返回一次，由调用方展示给用户）
     */
    public String generate(Long eimUserId) {
        // 同用户只允许 1 个活跃令牌：先作废旧令牌，缩小暴力破解面
        String userKey = USER_TICKET_PREFIX + eimUserId;
        Object oldTicket = redisTemplate.opsForValue().get(userKey);
        if (oldTicket != null) {
            redisTemplate.delete(TICKET_PREFIX + oldTicket);
        }

        String ticket = randomTicket();
        String value = eimUserId + ":" + System.currentTimeMillis();

        redisTemplate.opsForValue().set(
                TICKET_PREFIX + ticket, value, TICKET_TTL_SECONDS, TimeUnit.SECONDS);
        redisTemplate.opsForValue().set(
                userKey, ticket, TICKET_TTL_SECONDS, TimeUnit.SECONDS);

        log.info("[令牌授权] 生成令牌: eimUserId={}, ttl={}s", eimUserId, TICKET_TTL_SECONDS);
        return ticket;
    }

    /**
     * 原子消费令牌（先删后验），返回对应的 EIM 用户 ID
     * @param ticket 8 位令牌
     * @return eimUserId；令牌不存在/已过期/格式非法时返回 null
     */
    public Long consume(String ticket) {
        if (ticket == null || !ticket.matches("[A-Za-z0-9]{8}")) {
            return null;
        }

        String value = redisTemplate.execute(
                CONSUME_SCRIPT, Collections.singletonList(TICKET_PREFIX + ticket));

        if (value == null || value.isEmpty()) {
            return null;
        }

        int idx = value.indexOf(':');
        if (idx <= 0) {
            return null;
        }

        try {
            long eimUserId = Long.parseLong(value.substring(0, idx));
            // 清理该用户的活跃令牌映射
            redisTemplate.delete(USER_TICKET_PREFIX + eimUserId);
            log.info("[令牌授权] 消费令牌成功: eimUserId={}", eimUserId);
            return eimUserId;
        } catch (NumberFormatException e) {
            log.warn("[令牌授权] 令牌 value 解析失败: {}", value);
            return null;
        }
    }

    /**
     * 校验失败限流：每 IP 在窗口内累计失败次数，超过阈值返回 true（应拒绝请求）
     */
    public boolean isIpBlocked(String ip) {
        String key = FAIL_PREFIX + ip;
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redisTemplate.expire(key, FAIL_WINDOW_SECONDS, TimeUnit.SECONDS);
        }
        return count != null && count > FAIL_MAX_ATTEMPTS;
    }

    /** 校验成功后清除该 IP 的失败计数 */
    public void clearFailure(String ip) {
        redisTemplate.delete(FAIL_PREFIX + ip);
    }

    /**
     * 生成 8 位令牌：4 位数字 + 4 位大小写字母，SecureRandom 打乱排列
     */
    private String randomTicket() {
        List<Character> chars = new ArrayList<>(8);
        for (int i = 0; i < 4; i++) {
            chars.add(DIGITS.charAt(SECURE_RANDOM.nextInt(DIGITS.length())));
        }
        for (int i = 0; i < 4; i++) {
            chars.add(LETTERS.charAt(SECURE_RANDOM.nextInt(LETTERS.length())));
        }
        Collections.shuffle(chars, SECURE_RANDOM);
        StringBuilder sb = new StringBuilder(8);
        for (char c : chars) {
            sb.append(c);
        }
        return sb.toString();
    }
}
