package com.im.pivot.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import java.util.concurrent.TimeUnit;

/**
 * EIM 用户 Token 存储服务
 * 将签发的最新 token 存入 Redis：
 * - accessToken  TTL 30 分钟
 * - refreshToken TTL 7 天
 * 刷新时比对 Redis 中存储的 refreshToken 整串（不匹配即拒绝续期），
 * 登出/被踢下线时删除 key，使已签发的 token 立即失效（无法再续期）。
 * 不引入 jti，采用整串比对方式实现"单次有效"轮换语义。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EimTokenService {
    private static final String EIM_TOKEN_PREFIX = "eim:token:";
    private static final String EIM_REFRESH_PREFIX = "eim:refresh:";
    private static final long ACCESS_TTL_MINUTES = 30;
    private static final long REFRESH_TTL_DAYS = 7;
    private final RedisTemplate<String, Object> redisTemplate;

    /**
     * 登录/刷新成功后存储最新 token 对
     */
    public void storeTokens(String username, String accessToken, String refreshToken) {
        redisTemplate.opsForValue().set(
                EIM_TOKEN_PREFIX + username,
                accessToken,
                ACCESS_TTL_MINUTES, TimeUnit.MINUTES
        );
        redisTemplate.opsForValue().set(
                EIM_REFRESH_PREFIX + username,
                refreshToken,
                REFRESH_TTL_DAYS, TimeUnit.DAYS
        );
    }

    /**
     * 刷新时校验传入的 refreshToken 是否仍是服务端记录的最新一份
     * @return true=匹配（可以续期），false=已登出/被踢/token 已失效（拒绝续期）
     */
    public boolean isRefreshTokenValid(String username, String refreshToken) {
        String storedRefreshToken = (String) redisTemplate.opsForValue()
                .get(EIM_REFRESH_PREFIX + username);
        return storedRefreshToken != null && storedRefreshToken.equals(refreshToken);
    }

    /**
     * 登出/被踢下线：删除该用户的 token 记录，已签发 token 立即失效
     */
    public void invalidate(String username) {
        redisTemplate.delete(EIM_TOKEN_PREFIX + username);
        redisTemplate.delete(EIM_REFRESH_PREFIX + username);
        log.info("[EIM Token失效] username={}", username);
    }

    /**
     * 该账号是否仍持有有效会话（供 WebSocket 握手校验）。
     *
     * <p>JWT 由 im-auth 签发、业务侧本地验签，验签只检查「签名 + exp」，
     * 查不出令牌是否已被吊销。因此在握手时补查一次会话记录：
     * 记录不存在意味着「未登录 / 已登出 / 被顶号 / 服务重启清理过」，
     * 此时虽然 accessToken 可能还没到 30 分钟过期，也必须拒绝建连，
     * 否则会出现「清了 token 却还能连上 WSS」的漏洞。</p>
     *
     * <p>Redis 故障与「会话不存在」必须区分对待：前者放行（可用性优先，
     * 否则一次抖动会让全部 WebSocket 不可用），后者拒绝。</p>
     */
    public boolean hasActiveSession(String username) {
        if (username == null || username.isBlank()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(EIM_REFRESH_PREFIX + username));
        } catch (Exception e) {
            log.warn("[EIM 会话校验] Redis 不可用，放行握手: username={}, error={}", username, e.getMessage());
            return true;
        }
    }
}
