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
 * 用户 -> 业务节点路由表（在线表）。
 *
 * <p>按业务命名空间隔离，避免不同通道互相覆盖：
 * <ul>
 *   <li>{@link #NAMESPACE_PRIVATE}：私聊（key: im:private:user-node:{username}）</li>
 *   <li>{@link #NAMESPACE_VOICE}：语音通话信令（key: im:voice:user-node:{username}）</li>
 * </ul>
 * 值统一为 nodeId，节点挂掉/用户重连后由 TTL 与心跳自动修正。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserNodeRegistry {

    public static final String NAMESPACE_PRIVATE = "private";
    public static final String NAMESPACE_VOICE = "voice";
    /** 密聊：只有接收模式非 none 且已建立常驻密聊连接的用户才注册，查找不到即视为"无法发起" */
    public static final String NAMESPACE_SECRET = "secret";

    /**
     * 路由 TTL 必须显著大于客户端心跳间隔（WS 心跳 8 分钟）：
     * ack / 消息投递都按这张表查「目标用户在哪个节点」，注册一旦过期，
     * lookup 返回 null，回推会被当成「用户离线」静默丢弃。
     * 取心跳间隔的 2 倍（16 分钟），即使客户端连续丢一次心跳也不会过期。
     */
    private static final Duration TTL = Duration.ofSeconds(960);

    private static final DefaultRedisScript<Long> COMPARE_AND_DELETE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final NodeIdentity nodeIdentity;

    /**
     * ---------------- 私聊（默认命名空间） ----------------
     */

    public void register(String username) {
        register(NAMESPACE_PRIVATE, username);
    }

    /** HTTP/WS 心跳时续期；key 丢失时重新写入 */
    public void refresh(String username) {
        refresh(NAMESPACE_PRIVATE, username);
    }

    /**
     * 查询用户所在节点
     */
    public String lookup(String username) {
        return lookup(NAMESPACE_PRIVATE, username);
    }

    /** 只删除本节点写入的路由，避免旧连接退出时误删新连接的路由 */
    public void unregister(String username) {
        unregister(NAMESPACE_PRIVATE, username);
    }

    /**
     * ---------------- 按命名空间操作 ----------------
     */

    public void register(String namespace, String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(key(namespace, username), nodeIdentity.getNodeId(), TTL);
        } catch (Exception e) {
            log.warn("写入用户节点路由失败: ns={}, username={}, error={}", namespace, username, e.getMessage());
        }
    }

    /**
     * 刷新用户节点归属
     */
    public void refresh(String namespace, String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        try {
            Boolean extended = redisTemplate.expire(key(namespace, username), TTL);
            if (!Boolean.TRUE.equals(extended)) {
                register(namespace, username);
            }
        } catch (Exception e) {
            log.warn("刷新用户节点路由失败: ns={}, username={}, error={}", namespace, username, e.getMessage());
        }
    }

    /**
     * 查询用户所在节点
     */
    public String lookup(String namespace, String username) {
        if (username == null || username.isBlank()) {
            return null;
        }
        try {
            return redisTemplate.opsForValue().get(key(namespace, username));
        } catch (Exception e) {
            log.warn("查询用户节点路由失败: ns={}, username={}, error={}", namespace, username, e.getMessage());
            return null;
        }
    }

    /**
     * 批量查询路由：一次 MGET 拿到整批用户的节点，替代逐个 GET。
     * 消费端每批要查数百个用户的路由，逐个查会成为 Redis 往返瓶颈。
     *
     * @return username → nodeId；查不到的用户不在 map 中
     */
    public java.util.Map<String, String> lookupBatch(String namespace, java.util.Collection<String> usernames) {
        java.util.Map<String, String> result = new java.util.HashMap<>();
        if (usernames == null || usernames.isEmpty()) {
            return result;
        }
        java.util.List<String> names = new java.util.ArrayList<>(usernames);
        java.util.List<String> keys = names.stream().map(u -> key(namespace, u)).toList();
        try {
            java.util.List<String> values = redisTemplate.opsForValue().multiGet(keys);
            if (values != null) {
                for (int i = 0; i < names.size() && i < values.size(); i++) {
                    String nodeId = values.get(i);
                    if (nodeId != null && !nodeId.isBlank()) {
                        result.put(names.get(i), nodeId);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("批量查询用户节点路由失败: ns={}, count={}, error={}", namespace, names.size(), e.getMessage());
        }
        return result;
    }

    /**
     * 注销用户节点归属
     */
    public void unregister(String namespace, String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        try {
            redisTemplate.execute(COMPARE_AND_DELETE, List.of(key(namespace, username)), nodeIdentity.getNodeId());
        } catch (Exception e) {
            log.warn("删除用户节点路由失败: ns={}, username={}, error={}", namespace, username, e.getMessage());
        }
    }

    /**
     * 构造节点归属 Redis 键
     */
    private String key(String namespace, String username) {
        String ns = (namespace == null || namespace.isBlank()) ? NAMESPACE_PRIVATE : namespace;
        return "im:" + ns + ":user-node:" + username;
    }
}
