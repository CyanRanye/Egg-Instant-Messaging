package com.im.pivot.service;

import com.im.pivot.repository.PrivateMessageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 私聊未读数 Redis 计数器。
 *
 * 原实现每条私聊消息都执行一次 COUNT(*)；这里改成：
 * - 新消息：一次 Lua 同时 INCR 总未读 + 会话未读，并刷新 TTL；
 * - 已读：一次 Lua 同时 DECRBY 总未读 + 会话未读；
 * - 读取：优先 Redis，miss 时回源 DB 并回填；
 * - Redis 异常时回源 DB，不影响消息主流程。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UnreadCountService {

    private static final String TOTAL_KEY_PREFIX = "im:unread:total:";
    private static final String CONV_KEY_PREFIX = "im:unread:conv:";
    private static final long TTL_SECONDS = Duration.ofDays(7).toSeconds();

    private static final DefaultRedisScript<Long> INCREMENT_SCRIPT = new DefaultRedisScript<>("""
            local total = redis.call('INCRBY', KEYS[1], ARGV[1])
            redis.call('INCRBY', KEYS[2], ARGV[1])
            redis.call('EXPIRE', KEYS[1], ARGV[2])
            redis.call('EXPIRE', KEYS[2], ARGV[2])
            return total
            """, Long.class);

    private static final DefaultRedisScript<Long> DECREMENT_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 1 then
                local total = redis.call('DECRBY', KEYS[1], ARGV[1])
                if total < 0 then redis.call('SET', KEYS[1], 0) end
                redis.call('EXPIRE', KEYS[1], ARGV[2])
            end
            if redis.call('EXISTS', KEYS[2]) == 1 then
                local conv = redis.call('DECRBY', KEYS[2], ARGV[1])
                if conv < 0 then redis.call('SET', KEYS[2], 0) end
                redis.call('EXPIRE', KEYS[2], ARGV[2])
            end
            return 1
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final PrivateMessageRepository messageRepository;

    /** 新消息落库后调用：总未读 +1、会话未读 +1，返回新的总未读数；Redis 异常返回 -1 */
    public long increment(Long receiverId, Long senderId) {
        return increment(receiverId, senderId, 1);
    }

    /** 批量落库后按会话聚合，一次 INCRBY 累加多条消息 */
    public long increment(Long receiverId, Long senderId, long count) {
        if (receiverId == null || senderId == null || count <= 0) {
            return -1;
        }
        String totalKey = totalKey(receiverId);
        String convKey = convKey(receiverId, senderId);
        try {
            Long total = redisTemplate.execute(INCREMENT_SCRIPT,
                    List.of(totalKey, convKey), String.valueOf(count), String.valueOf(TTL_SECONDS));
            return total == null ? -1 : Math.max(0, total);
        } catch (Exception e) {
            log.warn("未读数自增失败，回退 DB: receiver={}, sender={}, count={}, error={}",
                    receiverId, senderId, count, e.getMessage());
            safeDelete(totalKey, convKey);
            return -1;
        }
    }

    /** 批量已读后调用：按实际更新条数减少总未读和会话未读 */
    public void decrement(Long receiverId, Long senderId, long count) {
        if (receiverId == null || senderId == null || count <= 0) {
            return;
        }
        String totalKey = totalKey(receiverId);
        String convKey = convKey(receiverId, senderId);
        try {
            redisTemplate.execute(DECREMENT_SCRIPT,
                    List.of(totalKey, convKey), String.valueOf(count), String.valueOf(TTL_SECONDS));
        } catch (Exception e) {
            log.warn("未读数扣减失败，回退 DB: receiver={}, sender={}, count={}, error={}",
                    receiverId, senderId, count, e.getMessage());
            safeDelete(totalKey, convKey);
        }
    }

    /**
     * 一键已读：删除总未读和该用户所有会话未读缓存。
     * DB 侧已全量标记已读，后续读取回源即可得到 0。
     */
    public void clearAll(Long receiverId) {
        if (receiverId == null) {
            return;
        }
        safeDelete(totalKey(receiverId));
        try (Cursor<String> cursor = redisTemplate.scan(ScanOptions.scanOptions()
                .match(CONV_KEY_PREFIX + receiverId + ":*")
                .count(500)
                .build())) {
            List<String> keys = new ArrayList<>();
            cursor.forEachRemaining(keys::add);
            if (!keys.isEmpty()) {
                redisTemplate.delete(keys);
            }
        } catch (Exception e) {
            log.warn("清空未读缓存失败，回退 DB: receiver={}, error={}", receiverId, e.getMessage());
        }
    }

    public long getTotal(Long receiverId) {
        if (receiverId == null) {
            return 0;
        }
        String key = totalKey(receiverId);
        try {
            String value = redisTemplate.opsForValue().get(key);
            if (value != null) {
                return parse(value);
            }
        } catch (Exception e) {
            log.warn("读取总未读数失败，回退 DB: receiver={}, error={}", receiverId, e.getMessage());
        }
        long count = messageRepository.countByReceiverIdAndIsReadFalse(receiverId);
        safeSet(key, count);
        return count;
    }

    /** 用户上线时强制从 DB 重建总未读，修复异步落库崩溃窗口造成的计数偏差 */
    public long rebuildTotal(Long receiverId) {
        if (receiverId == null) {
            return 0;
        }
        long count = messageRepository.countByReceiverIdAndIsReadFalse(receiverId);
        safeSet(totalKey(receiverId), count);
        return count;
    }

    public long getConversation(Long receiverId, Long senderId) {
        if (receiverId == null || senderId == null) {
            return 0;
        }
        String key = convKey(receiverId, senderId);
        try {
            String value = redisTemplate.opsForValue().get(key);
            if (value != null) {
                return parse(value);
            }
        } catch (Exception e) {
            log.warn("读取会话未读数失败，回退 DB: receiver={}, sender={}, error={}",
                    receiverId, senderId, e.getMessage());
        }
        long count = messageRepository.countByReceiverIdAndSenderIdAndIsReadFalse(receiverId, senderId);
        safeSet(key, count);
        return count;
    }

    /**
     * 批量读取多个会话的未读数：一次 multiGet，miss 的会话再回源 DB 批量统计。
     */
    public Map<Long, Long> getConversations(Long receiverId, Collection<Long> senderIds) {
        Map<Long, Long> result = new HashMap<>();
        if (receiverId == null || senderIds == null || senderIds.isEmpty()) {
            return result;
        }
        List<Long> ids = new ArrayList<>(senderIds);
        List<String> keys = ids.stream().map(id -> convKey(receiverId, id)).toList();
        List<String> values;
        try {
            values = redisTemplate.opsForValue().multiGet(keys);
        } catch (Exception e) {
            log.warn("批量读取会话未读数失败，回退 DB: receiver={}, error={}", receiverId, e.getMessage());
            values = null;
        }

        List<Long> miss = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            String value = values == null ? null : values.get(i);
            if (value != null) {
                result.put(ids.get(i), parse(value));
            } else {
                miss.add(ids.get(i));
            }
        }
        if (miss.isEmpty()) {
            return result;
        }

        Map<Long, Long> dbCounts = new HashMap<>();
        for (Object[] row : messageRepository.countUnreadBySenderIds(receiverId, miss)) {
            dbCounts.put((Long) row[0], ((Number) row[1]).longValue());
        }
        for (Long senderId : miss) {
            long count = dbCounts.getOrDefault(senderId, 0L);
            result.put(senderId, count);
            safeSet(convKey(receiverId, senderId), count);
        }
        return result;
    }

    private void safeSet(String key, long count) {
        try {
            redisTemplate.opsForValue().set(key, String.valueOf(count), Duration.ofDays(7));
        } catch (Exception e) {
            log.debug("未读数回填 Redis 失败: key={}, error={}", key, e.getMessage());
        }
    }

    private void safeDelete(String... keys) {
        try {
            redisTemplate.delete(List.of(keys));
        } catch (Exception ignored) {
            // Redis 不可用时无需继续处理，后续读取会自动回源 DB
        }
    }

    private long parse(String value) {
        try {
            return Math.max(0, Long.parseLong(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private String totalKey(Long receiverId) {
        return TOTAL_KEY_PREFIX + receiverId;
    }

    private String convKey(Long receiverId, Long senderId) {
        return CONV_KEY_PREFIX + receiverId + ":" + senderId;
    }
}
