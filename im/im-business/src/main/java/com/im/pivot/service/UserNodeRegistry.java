package com.im.pivot.service;

import com.im.pivot.config.NodeIdentity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/**
 * 用户 -> 业务节点路由表。
 *
 * 私聊消息持久化后，按接收方所在节点投递；节点挂掉/用户重连后由 TTL 与心跳自动修正。
 * key: im:private:user-node:{username} -> nodeId, TTL 120s。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserNodeRegistry {

    private static final String KEY_PREFIX = "im:private:user-node:";
    private static final Duration TTL = Duration.ofSeconds(120);

    private static final DefaultRedisScript<Long> COMPARE_AND_DELETE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final NodeIdentity nodeIdentity;

    public void register(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(key(username), nodeIdentity.getNodeId(), TTL);
        } catch (Exception e) {
            log.warn("写入用户节点路由失败: username={}, error={}", username, e.getMessage());
        }
    }

    /** HTTP/WS 心跳时续期；key 丢失时重新写入 */
    public void refresh(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        try {
            Boolean extended = redisTemplate.expire(key(username), TTL);
            if (!Boolean.TRUE.equals(extended)) {
                register(username);
            }
        } catch (Exception e) {
            log.warn("刷新用户节点路由失败: username={}, error={}", username, e.getMessage());
        }
    }

    public String lookup(String username) {
        if (username == null || username.isBlank()) {
            return null;
        }
        try {
            return redisTemplate.opsForValue().get(key(username));
        } catch (Exception e) {
            log.warn("查询用户节点路由失败: username={}, error={}", username, e.getMessage());
            return null;
        }
    }

    /** 只删除本节点写入的路由，避免旧连接退出时误删新连接的路由 */
    public void unregister(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        try {
            redisTemplate.execute(COMPARE_AND_DELETE, List.of(key(username)), nodeIdentity.getNodeId());
        } catch (Exception e) {
            log.warn("删除用户节点路由失败: username={}, error={}", username, e.getMessage());
        }
    }

    private String key(String username) {
        return KEY_PREFIX + username;
    }
}
