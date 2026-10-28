package com.im.pivot.service;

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
 * 私聊未读数的读缓存 + 写入口。
 *
 * <p>分层：</p>
 * <ul>
 *   <li><b>事实源</b>：`conversation_unread` 小表（见 {@link ConversationUnreadService}），
 *       每会话一行，行数随会话数增长而不是消息数；</li>
 *   <li><b>读缓存</b>：Redis 的 total / conv 两个计数器，miss 时回源小表并回填；</li>
 *   <li>Redis 异常时直接回源小表，不影响消息主流程。</li>
 * </ul>
 *
 * <p>与旧实现的区别：不再扫 `private_messages`，主表的 is_read 列与索引已删除。</p>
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

    private final StringRedisTemplate redisTemplate;
    private final ConversationUnreadService conversationUnreadService;

    // ==================== 写 ====================

    /** 单会话未读 +count，返回该接收者的新总未读；Redis 异常返回 -1 */
    public long increment(Long receiverId, Long senderId) {
        if (receiverId == null || senderId == null) {
            return -1;
        }
        Map<Long, Long> totals = incrementBatch(
                List.of(new ConversationUnreadService.Delta(receiverId, senderId, 1)));
        Long total = totals.get(receiverId);
        return total == null ? -1 : total;
    }

    /**
     * 批量累加未读：先把增量写进小表（事实源），再更新 Redis 缓存。
     *
     * <p>DB 写失败直接抛出，交给消费端触发 MQ 重试；重投时主表 INSERT IGNORE 返回 0 行，
     * 调用方不会再生成增量，所以不会重复计数。</p>
     *
     * @return 每个接收者的最新总未读（取整批中最后一次 Redis 返回值）；Redis 异常时该接收者无 key
     */
    public Map<Long, Long> incrementBatch(List<ConversationUnreadService.Delta> deltas) {
        Map<Long, Long> totals = new HashMap<>();
        if (deltas == null || deltas.isEmpty()) {
            return totals;
        }

        try {
            conversationUnreadService.incrementBatch(deltas);
        } catch (Exception e) {
            throw new IllegalStateException("未读计数落库失败, size=" + deltas.size(), e);
        }

        for (ConversationUnreadService.Delta delta : deltas) {
            long total = incrementRedis(delta.receiverId(), delta.senderId(), delta.count());
            if (total >= 0) {
                totals.put(delta.receiverId(), total);
            }
        }
        return totals;
    }

    private long incrementRedis(Long receiverId, Long senderId, long count) {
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
            log.warn("未读数自增失败，回源小表: receiver={}, sender={}, count={}, error={}",
                    receiverId, senderId, count, e.getMessage());
            safeDelete(totalKey, convKey);
            return -1;
        }
    }

    /** 清单个会话：小表改一行 + 清掉 Redis 缓存，下次读取自动回源 */
    public void clearConversation(Long receiverId, Long senderId) {
        if (receiverId == null || senderId == null) {
            return;
        }
        try {
            conversationUnreadService.clearConversation(receiverId, senderId);
        } catch (Exception e) {
            log.warn("清除会话未读失败: receiver={}, sender={}, error={}", receiverId, senderId, e.getMessage());
        }
        safeDelete(convKey(receiverId, senderId), totalKey(receiverId));
    }

    /**
     * 消息撤回后调用：接收方该会话未读 -1（最低 0），并清掉缓存让下次读取回源小表。
     *
     * <p>撤回只发生在发送后的短时间内，接收方多数还没打开会话；若已打开过，
     * 计数本就是 0，GREATEST 会保持在 0。</p>
     */
    public void decrementByRecall(Long receiverId, Long senderId) {
        if (receiverId == null || senderId == null) {
            return;
        }
        try {
            conversationUnreadService.decrementConversation(receiverId, senderId);
        } catch (Exception e) {
            log.warn("撤回扣减未读失败: receiver={}, sender={}, error={}",
                    receiverId, senderId, e.getMessage());
        }
        safeDelete(convKey(receiverId, senderId), totalKey(receiverId));
    }

    /** 一键已读：小表按接收者批量清零 + 清空该用户的 Redis 缓存 */
    public void clearAll(Long receiverId) {
        if (receiverId == null) {
            return;
        }
        try {
            conversationUnreadService.clearAll(receiverId);
        } catch (Exception e) {
            log.warn("清空未读失败: receiver={}, error={}", receiverId, e.getMessage());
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
            log.warn("清空未读缓存失败: receiver={}, error={}", receiverId, e.getMessage());
        }
    }

    // ==================== 读 ====================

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
            log.warn("读取总未读数失败，回源小表: receiver={}, error={}", receiverId, e.getMessage());
        }
        long count = conversationUnreadService.totalOf(receiverId);
        safeSet(key, count);
        return count;
    }

    /** 用户上线时强制从小表重建总未读，修复异步落库崩溃窗口造成的计数偏差 */
    public long rebuildTotal(Long receiverId) {
        if (receiverId == null) {
            return 0;
        }
        long count = conversationUnreadService.totalOf(receiverId);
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
            log.warn("读取会话未读数失败，回源小表: receiver={}, sender={}, error={}",
                    receiverId, senderId, e.getMessage());
        }
        long count = conversationUnreadService.countOf(receiverId, senderId);
        safeSet(key, count);
        return count;
    }

    /** 批量读取多个会话的未读数：一次 multiGet，miss 的会话再回源小表批量查 */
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
            log.warn("批量读取会话未读数失败，回源小表: receiver={}, error={}", receiverId, e.getMessage());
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

        Map<Long, Long> fromDb = conversationUnreadService.countsOf(receiverId, miss);
        for (Long senderId : miss) {
            long count = fromDb.getOrDefault(senderId, 0L);
            result.put(senderId, count);
            safeSet(convKey(receiverId, senderId), count);
        }
        return result;
    }

    // ==================== 工具 ====================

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
            // Redis 不可用时无需继续处理，后续读取会自动回源小表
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
