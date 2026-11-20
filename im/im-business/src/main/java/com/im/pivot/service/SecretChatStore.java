package com.im.pivot.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 密聊会话与消息的 Redis 存储层。
 *
 * <p><b>不落库</b>是本功能的硬约束：会话与消息只存在于 Redis，且消息 key 带 30 秒 TTL，
 * 到期由 Redis 物理删除；会话由「任一方主动断开 / 账号级下线 / TTL 兜底」三重清理。
 * 因此这里绝不引入 JPA Repository。</p>
 *
 * <p>Redis key 一览：</p>
 * <ul>
 *   <li>{@code im:secret:session:{sid}} → Hash：a、b、createdAt（TTL 24h 兜底）</li>
 *   <li>{@code im:secret:user-sessions:{username}} → Set&lt;sid&gt;：某用户的会话索引</li>
 *   <li>{@code im:secret:msg:{sid}:{mid}} → String：单条消息 JSON（TTL 30s）</li>
 *   <li>{@code im:secret:session-msgs:{sid}} → Set&lt;mid&gt;：会话的消息索引（用于主动断开时立即删 key）</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SecretChatStore {

    /** 密聊消息存活时间：推送后 30 秒服务端删除 key。 */
    public static final Duration MESSAGE_TTL = Duration.ofSeconds(30);
    /** 会话兜底 TTL：正常使用下会话由主动断开/下线即时清理，这里只防止进程被强杀后残留。 */
    private static final Duration SESSION_TTL = Duration.ofHours(24);

    private static final String SESSION_PREFIX = "im:secret:session:";
    private static final String USER_SESSIONS_PREFIX = "im:secret:user-sessions:";
    private static final String MSG_PREFIX = "im:secret:msg:";
    private static final String SESSION_MSGS_PREFIX = "im:secret:session-msgs:";

    private final RedisTemplate<String, Object> redisTemplate;

    /** 创建或复用会话：同一对用户（与顺序无关）只保留一个会话。 */
    public Session createOrGet(String userA, String userB, long sessionId) {
        Session existing = findBetween(userA, userB);
        if (existing != null) {
            return existing;
        }
        String sid = String.valueOf(sessionId);
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", sid);
        fields.put("a", userA);
        fields.put("b", userB);
        fields.put("createdAt", System.currentTimeMillis());
        try {
            redisTemplate.opsForHash().putAll(SESSION_PREFIX + sid, fields);
            redisTemplate.expire(SESSION_PREFIX + sid, SESSION_TTL);
            redisTemplate.opsForSet().add(USER_SESSIONS_PREFIX + userA, sid);
            redisTemplate.opsForSet().add(USER_SESSIONS_PREFIX + userB, sid);
        } catch (Exception e) {
            log.warn("创建密聊会话失败: {} -> {}, error={}", userA, userB, e.getMessage());
            return null;
        }
        return new Session(sid, userA, userB);
    }

    /** 查询双方之间已存在的会话（与 a/b 顺序无关）。 */
    public Session findBetween(String userA, String userB) {
        Set<Object> ids = safeMembers(USER_SESSIONS_PREFIX + userA);
        if (ids.isEmpty()) {
            return null;
        }
        // 以会话较少的用户为入口，减少读取
        Set<Object> scan = ids;
        Set<Object> other = safeMembers(USER_SESSIONS_PREFIX + userB);
        if (other.size() < scan.size()) {
            scan = other;
        }
        for (Object id : scan) {
            Session s = get(String.valueOf(id));
            if (s != null && s.belongsTo(userA) && s.belongsTo(userB)) {
                return s;
            }
        }
        return null;
    }

    /** 读取单个会话；不存在返回 null。 */
    public Session get(String sid) {
        if (sid == null || sid.isBlank()) {
            return null;
        }
        try {
            Map<Object, Object> fields = redisTemplate.opsForHash().entries(SESSION_PREFIX + sid);
            if (fields.isEmpty()) {
                return null;
            }
            Object a = fields.get("a");
            Object b = fields.get("b");
            if (a == null || b == null) {
                return null;
            }
            String sessionId = fields.get("id") == null ? sid : String.valueOf(fields.get("id"));
            return new Session(sessionId, a.toString(), b.toString());
        } catch (Exception e) {
            log.warn("读取密聊会话失败: sid={}, error={}", sid, e.getMessage());
            return null;
        }
    }

    /** 会话是否仍存在（用于发消息前快速校验）。 */
    public boolean exists(String sid) {
        return get(sid) != null;
    }

    /** 某用户的全部会话（自动剔除已过期的索引项）。 */
    public List<Session> listByUser(String username) {
        Set<Object> ids = safeMembers(USER_SESSIONS_PREFIX + username);
        List<Session> result = new ArrayList<>();
        for (Object id : ids) {
            String sid = String.valueOf(id);
            Session session = get(sid);
            if (session == null) {
                try {
                    redisTemplate.opsForSet().remove(USER_SESSIONS_PREFIX + username, sid);
                } catch (Exception ignored) {
                    // 索引清理失败不影响本次返回
                }
                continue;
            }
            result.add(session);
        }
        return result;
    }

    /** 存储一条消息，30 秒 TTL；同时登记到会话消息索引以便主动断开时立即删除。 */
    public void saveMessage(String sid, String mid, Map<String, Object> payload) {
        try {
            redisTemplate.opsForValue().set(MSG_PREFIX + sid + ":" + mid, payload, MESSAGE_TTL);
            redisTemplate.opsForSet().add(SESSION_MSGS_PREFIX + sid, mid);
        } catch (Exception e) {
            log.warn("保存密聊消息失败: sid={}, mid={}, error={}", sid, mid, e.getMessage());
        }
    }

    /** 删除某个会话及其全部消息 key 与索引；返回会话双方，便于推送 session_ended。 */
    public Session delete(String sid) {
        Session session = get(sid);
        if (session == null) {
            return null;
        }
        try {
            Set<Object> mids = safeMembers(SESSION_MSGS_PREFIX + sid);
            if (!mids.isEmpty()) {
                String[] msgKeys = mids.stream().map(m -> MSG_PREFIX + sid + ":" + m).toArray(String[]::new);
                redisTemplate.delete(List.of(msgKeys));
            }
        } catch (Exception e) {
            log.warn("删除密聊消息失败: sid={}, error={}", sid, e.getMessage());
        }
        try {
            redisTemplate.delete(List.of(
                    SESSION_PREFIX + sid,
                    SESSION_MSGS_PREFIX + sid));
            redisTemplate.opsForSet().remove(USER_SESSIONS_PREFIX + session.a(), sid);
            redisTemplate.opsForSet().remove(USER_SESSIONS_PREFIX + session.b(), sid);
        } catch (Exception e) {
            log.warn("删除密聊会话索引失败: sid={}, error={}", sid, e.getMessage());
        }
        return session;
    }

    private Set<Object> safeMembers(String key) {
        try {
            Set<Object> members = redisTemplate.opsForSet().members(key);
            return members == null ? Collections.emptySet() : members;
        } catch (Exception e) {
            log.warn("读取 Redis Set 失败: key={}, error={}", key, e.getMessage());
            return Collections.emptySet();
        }
    }

    /** 密聊会话快照。 */
    public record Session(String id, String a, String b) {
        public boolean belongsTo(String username) {
            return a.equals(username) || b.equals(username);
        }

        public String peerOf(String username) {
            return a.equals(username) ? b : a;
        }
    }
}
