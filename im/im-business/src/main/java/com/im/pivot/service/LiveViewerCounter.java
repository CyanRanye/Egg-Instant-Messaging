package com.im.pivot.service;

import com.im.pivot.config.NodeIdentity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 直播间观众数：按节点分别计数，读取时汇总。
 *
 * <p><b>为什么不是单个计数器</b>：观众分散在多个业务节点上（媒体面经 sfu-server 中转，
 * 观众落在哪个节点都能看），单点 INCR 会被多个节点互相覆盖，节点崩溃也无法回收。
 * 这里用 Hash 存「节点 → 本节点观众数」，每个节点只写自己那个 field。</p>
 *
 * <p><b>键</b>：{@code live:viewers:{roomId}}，field = nodeId，value = 连接数，TTL 180s；
 * 有观众的节点每 60s 续期一次，节点崩溃后其 field 随 TTL 自然过期，
 * 不会留下永远清不掉的幽灵人数。</p>
 *
 * <p><b>口径</b>：统计的是「本节点到该房间的 WebSocket 连接数」，
 * 同一账号多标签页会各计 1 —— 与 B 站「人气」而非「去重 UV」的展示口径一致，
 * 换来的是 O(1) 的增减成本，不需要维护全局在线集合。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LiveViewerCounter {

    private static final String KEY_PREFIX = "live:viewers:";
    private static final Duration TTL = Duration.ofSeconds(180);
    /**
     * 汇总结果缓存 1s：与观众数广播节拍对齐。
     * 进房读取与每秒广播都走缓存，只有缓存缺失或显式 {@link #refresh} 才回源 HGETALL。
     */
    private static final long CACHE_MILLIS = 1000L;

    private final StringRedisTemplate redisTemplate;
    private final NodeIdentity nodeIdentity;

    private final ConcurrentHashMap<String, CachedCount> cache = new ConcurrentHashMap<>();

    /**
     * 进房脚本：自增本节点计数 + 续期 TTL，一次往返完成。
     * 拆成 HINCRBY + EXPIRE 两条命令时，中间失败会让 field 没有 TTL 保护。
     */
    private static final DefaultRedisScript<Long> JOIN_SCRIPT = new DefaultRedisScript<>("""
            local v = redis.call('HINCRBY', KEYS[1], ARGV[1], 1)
            redis.call('EXPIRE', KEYS[1], ARGV[2])
            return v
            """, Long.class);

    /**
     * 离房脚本：自减本节点计数，归零即摘除 field，并续期 TTL，一次往返完成。
     * 原子执行保证「减到 0 删除」与「续期」之间不会被其他节点插队。
     */
    private static final DefaultRedisScript<Long> LEAVE_SCRIPT = new DefaultRedisScript<>("""
            local v = redis.call('HINCRBY', KEYS[1], ARGV[1], -1)
            if v <= 0 then
              redis.call('HDEL', KEYS[1], ARGV[1])
              v = 0
            end
            redis.call('EXPIRE', KEYS[1], ARGV[2])
            return v
            """, Long.class);

    /** 本节点新增一个观众 */
    public void join(String roomId) {
        if (roomId == null) {
            return;
        }
        try {
            redisTemplate.execute(JOIN_SCRIPT, List.of(key(roomId)),
                    nodeIdentity.getNodeId(), String.valueOf(TTL.getSeconds()));
            adjust(roomId, 1);
        } catch (Exception e) {
            log.warn("观众数自增失败: room={}, error={}", roomId, e.getMessage());
        }
    }

    /** 本节点减少一个观众；计数归零时由脚本原子摘除本节点 field */
    public void leave(String roomId) {
        if (roomId == null) {
            return;
        }
        try {
            redisTemplate.execute(LEAVE_SCRIPT, List.of(key(roomId)),
                    nodeIdentity.getNodeId(), String.valueOf(TTL.getSeconds()));
            adjust(roomId, -1);
        } catch (Exception e) {
            log.warn("观众数自减失败: room={}, error={}", roomId, e.getMessage());
        }
    }

    /** 房间结束：所有节点的计数一起清掉 */
    public void clearRoom(String roomId) {
        if (roomId == null) {
            return;
        }
        try {
            redisTemplate.delete(key(roomId));
        } catch (Exception e) {
            log.warn("清空观众数失败: room={}, error={}", roomId, e.getMessage());
        } finally {
            cache.remove(roomId);
        }
    }

    /** 由本节点续期（只续自己所在 key 的 TTL，不影响其他节点写入） */
    public void renewTtl(String roomId) {
        if (roomId == null) {
            return;
        }
        try {
            redisTemplate.expire(key(roomId), TTL);
        } catch (Exception e) {
            log.debug("观众数 TTL 续期失败: room={}, error={}", roomId, e.getMessage());
        }
    }

    /** 汇总所有节点的观众数，带 1s 本地缓存 */
    public int total(String roomId) {
        if (roomId == null) {
            return 0;
        }
        long now = System.currentTimeMillis();
        CachedCount cached = cache.get(roomId);
        if (cached != null && cached.expireAt() > now) {
            return cached.count();
        }
        return refresh(roomId);
    }

    /**
     * 强制回源汇总：只用于「需要强一致」的一次性场景（建房、房间结束、diagnostic），
     * 不要放进每秒节拍——那会把 1s 缓存彻底绕过，退化成每房间每秒一次 HGETALL。
     * 节拍广播请用 {@link #totals}（批量 + 缓存）。
     *
     * <p>Redis 异常时退回上次缓存值，宁可人数短暂不动，也不要让列表接口 500。</p>
     */
    public int refresh(String roomId) {
        int count = 0;
        try {
            Map<Object, Object> fields = redisTemplate.opsForHash().entries(key(roomId));
            for (Object value : fields.values()) {
                count += parse(value);
            }
            cache.put(roomId, new CachedCount(count, System.currentTimeMillis() + CACHE_MILLIS));
            return count;
        } catch (Exception e) {
            log.warn("汇总观众数失败: room={}, error={}", roomId, e.getMessage());
            CachedCount cached = cache.get(roomId);
            return cached != null ? cached.count() : 0;
        }
    }

    /** 批量汇总（房间列表用）：一次 pipeline 取多个 key，避免逐房间往返 */
    public Map<String, Integer> totals(Collection<String> roomIds) {
        Map<String, Integer> result = new HashMap<>();
        if (roomIds == null || roomIds.isEmpty()) {
            return result;
        }
        long now = System.currentTimeMillis();
        for (String roomId : roomIds) {
            CachedCount cached = cache.get(roomId);
            if (cached != null && cached.expireAt() > now) {
                result.put(roomId, cached.count());
            }
        }
        List<String> missing = roomIds.stream().filter(id -> !result.containsKey(id)).toList();
        if (missing.isEmpty()) {
            return result;
        }
        try {
            List<String> keys = missing.stream().map(this::key).toList();
            List<Object> values = redisTemplate.executePipelined(
                    (org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
                        for (String key : keys) {
                            connection.hashCommands().hGetAll(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        }
                        return null;
                    });
            for (int i = 0; i < missing.size(); i++) {
                int count = 0;
                Object raw = i < values.size() ? values.get(i) : null;
                if (raw instanceof Map<?, ?> map) {
                    for (Object value : map.values()) {
                        count += parse(value);
                    }
                }
                result.put(missing.get(i), count);
                cache.put(missing.get(i), new CachedCount(count, now + CACHE_MILLIS));
            }
        } catch (Exception e) {
            log.warn("批量汇总观众数失败: count={}, error={}", missing.size(), e.getMessage());
            for (String roomId : missing) {
                result.putIfAbsent(roomId, 0);
            }
        }
        return result;
    }

    /**
     * 本节点读数变化时同步本地缓存：缓存有效就原子加减，保证随后 {@link #total} 拿到的是
     * 「缓存值 + 本次进出」而不是把缓存丢弃、迫使进房路径再打一次 HGETALL；
     * 缓存不存在或已过期则跳过，下次 {@link #total} 自然回源。
     */
    private void adjust(String roomId, int delta) {
        long now = System.currentTimeMillis();
        cache.computeIfPresent(roomId, (id, cached) -> cached.expireAt() <= now
                ? null
                : new CachedCount(Math.max(0, cached.count() + delta), cached.expireAt()));
    }

    private int parse(Object value) {
        if (value == null) {
            return 0;
        }
        try {
            // pipeline 拿回来的是原始字节，普通 entries() 拿回来的是反序列化后的字符串，两者都要兼容
            if (value instanceof byte[] bytes) {
                return Integer.parseInt(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
            }
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private String key(String roomId) {
        return KEY_PREFIX + roomId;
    }

    private record CachedCount(int count, long expireAt) {
    }
}
