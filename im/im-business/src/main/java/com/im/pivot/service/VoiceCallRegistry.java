package com.im.pivot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/**
 * 语音通话状态表（Redis）。
 *
 * <p>通话状态放在 Redis 而不是进程内 Map，原因：
 * 跨节点部署时，A 在节点 1、B 在节点 2，双方的「忙/空闲」必须共享同一份真相；
 * 进程挂掉后内存态会永久残留，而 Redis 靠 TTL 自动自愈。</p>
 *
 * <p>key 设计：
 * <ul>
 *   <li>{@code im:voice:call:{callId}} -> 通话对象 JSON</li>
 *   <li>{@code im:voice:user-call:{username}} -> callId（双向索引，用于「查我当前这通电话」）</li>
 * </ul>
 * 建话采用 Lua 原子写入两侧索引，天然防并发抢占同一被叫。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VoiceCallRegistry {

    public static final String STATE_RINGING = "RINGING";
    public static final String STATE_ESTABLISHED = "ESTABLISHED";

    /** 通话态 TTL：客户端每 20s 心跳续期，进程崩溃后最多 5 分钟自动释放 */
    private static final Duration CALL_TTL = Duration.ofMinutes(5);

    private static final String CALL_PREFIX = "im:voice:call:";
    private static final String USER_CALL_PREFIX = "im:voice:user-call:";

    /**
     * 返回：1 创建成功 / 0 被叫忙 / 2 主叫已在通话中
     */
    private static final DefaultRedisScript<Long> CREATE_CALL = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 1 then return 0 end
            if redis.call('EXISTS', KEYS[2]) == 1 then return 2 end
            redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2])
            redis.call('SET', KEYS[2], ARGV[1], 'EX', ARGV[2])
            redis.call('SET', KEYS[3], ARGV[3], 'EX', ARGV[2])
            return 1
            """, Long.class);

    /**
     * 只删除仍指向本次 callId 的索引，避免误删用户新发起的通话
     */
    private static final DefaultRedisScript<Long> END_CALL = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then redis.call('DEL', KEYS[1]) end
            if redis.call('GET', KEYS[2]) == ARGV[1] then redis.call('DEL', KEYS[2]) end
            redis.call('DEL', KEYS[3])
            return 1
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    /** 一次通话的不可变快照 */
    public record Call(
            String callId,
            String caller,
            String callee,
            String state,
            long createdAt,
            long answeredAt
    ) {
        /**
         * 是否处于响铃（未接通）状态
         */
        public boolean isRinging() {
            return STATE_RINGING.equals(state);
        }

        /**
         * 是否已接通
         */
        public boolean isEstablished() {
            return STATE_ESTABLISHED.equals(state);
        }

        /**
         * 判断用户是否参与本次通话
         */
        public boolean involves(String user) {
            return caller.equals(user) || callee.equals(user);
        }

        /**
         * 取通话对端：主叫返回被叫，被叫返回主叫，无关用户返回 null
         */
        public String peerOf(String user) {
            if (caller.equals(user)) return callee;
            if (callee.equals(user)) return caller;
            return null;
        }
    }

    /**
     * 原子创建通话。
     *
     * @return 1 成功；0 被叫忙；2 主叫已在通话中
     */
    public int tryCreate(String callId, String caller, String callee) {
        String payload = toJson(new Call(callId, caller, callee, STATE_RINGING,
                System.currentTimeMillis(), 0L));
        try {
            Long result = redisTemplate.execute(
                    CREATE_CALL,
                    List.of(userCallKey(callee), userCallKey(caller), callKey(callId)),
                    callId,
                    String.valueOf(CALL_TTL.toSeconds()),
                    payload);
            return result == null ? 1 : result.intValue();
        } catch (Exception e) {
            /**
             * Redis 故障时放行：单节点内的通话不应因为状态表不可用而完全不可用
             */
            log.error("写入通话状态失败（放行本次呼叫）: callId={}, error={}", callId, e.getMessage());
            return 1;
        }
    }

    /**
     * 查询通话状态
     */
    public Call get(String callId) {
        if (callId == null || callId.isBlank()) return null;
        try {
            String raw = redisTemplate.opsForValue().get(callKey(callId));
            if (raw == null) return null;
            return fromJson(raw);
        } catch (Exception e) {
            log.warn("读取通话状态失败: callId={}, error={}", callId, e.getMessage());
            return null;
        }
    }

    /**
     * 查询用户当前通话 ID
     */
    public String currentCallId(String username) {
        if (username == null || username.isBlank()) return null;
        try {
            return redisTemplate.opsForValue().get(userCallKey(username));
        } catch (Exception e) {
            log.warn("读取用户通话索引失败: user={}, error={}", username, e.getMessage());
            return null;
        }
    }

    /**
     * 查用户当前通话。索引存在但通话对象已过期时视为脏数据，顺手清掉索引。
     */
    public Call currentCall(String username) {
        String callId = currentCallId(username);
        if (callId == null) return null;
        Call call = get(callId);
        if (call == null) {
            clearIndex(username, callId);
            return null;
        }
        if (!call.involves(username)) {
            /**
             * 索引串了（极小概率），以通话对象为准
             */
            clearIndex(username, callId);
            return null;
        }
        return call;
    }

    /**
     * 标记通话已接通
     */
    public void markEstablished(Call call) {
        if (call == null) return;
        Call updated = new Call(call.callId(), call.caller(), call.callee(),
                STATE_ESTABLISHED, call.createdAt(), System.currentTimeMillis());
        try {
            redisTemplate.opsForValue().set(callKey(call.callId()), toJson(updated), CALL_TTL);
            redisTemplate.expire(userCallKey(call.caller()), CALL_TTL);
            redisTemplate.expire(userCallKey(call.callee()), CALL_TTL);
        } catch (Exception e) {
            log.warn("更新通话状态失败: callId={}, error={}", call.callId(), e.getMessage());
        }
    }

    /**
     * 结束通话并清理状态
     */
    public void end(Call call) {
        if (call == null) return;
        try {
            redisTemplate.execute(
                    END_CALL,
                    List.of(userCallKey(call.caller()), userCallKey(call.callee()), callKey(call.callId())),
                    call.callId());
        } catch (Exception e) {
            log.warn("清理通话状态失败: callId={}, error={}", call.callId(), e.getMessage());
        }
    }

    /** 心跳续期：通话中每 20s 续一次，避免长通话被 TTL 误清 */
    public void touch(String username) {
        Call call = currentCall(username);
        if (call == null) return;
        try {
            redisTemplate.expire(callKey(call.callId()), CALL_TTL);
            redisTemplate.expire(userCallKey(call.caller()), CALL_TTL);
            redisTemplate.expire(userCallKey(call.callee()), CALL_TTL);
        } catch (Exception e) {
            log.debug("续期通话状态失败: user={}, error={}", username, e.getMessage());
        }
    }

    /**
     * 清理通话索引键
     */
    private void clearIndex(String username, String callId) {
        try {
            redisTemplate.execute(END_CALL_INDEX_ONLY, List.of(userCallKey(username)), callId);
        } catch (Exception e) {
            log.debug("清理通话索引失败: user={}, error={}", username, e.getMessage());
        }
    }

    private static final DefaultRedisScript<Long> END_CALL_INDEX_ONLY = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) end
            return 0
            """, Long.class);

    /**
     * 构造通话 Redis 键
     */
    private String callKey(String callId) {
        return CALL_PREFIX + callId;
    }

    /**
     * 构造用户当前通话 Redis 键
     */
    private String userCallKey(String username) {
        return USER_CALL_PREFIX + username;
    }

    /**
     * 序列化通话状态
     */
    private String toJson(Call call) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("callId", call.callId());
        node.put("caller", call.caller());
        node.put("callee", call.callee());
        node.put("state", call.state());
        node.put("createdAt", call.createdAt());
        node.put("answeredAt", call.answeredAt());
        return node.toString();
    }

    /**
     * 反序列化通话状态
     */
    private Call fromJson(String raw) {
        try {
            JsonNode node = objectMapper.readTree(raw);
            return new Call(
                    node.path("callId").asText(null),
                    node.path("caller").asText(null),
                    node.path("callee").asText(null),
                    node.path("state").asText(STATE_RINGING),
                    node.path("createdAt").asLong(0L),
                    node.path("answeredAt").asLong(0L));
        } catch (Exception e) {
            log.warn("解析通话状态失败: {}", e.getMessage());
            return null;
        }
    }
}
