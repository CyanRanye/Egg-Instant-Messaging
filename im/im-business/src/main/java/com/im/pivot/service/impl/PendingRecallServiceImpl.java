package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 异步落库下的“先撤回、后落库”竞态兜底。
 *
 * 消息 ACK 后到真正落库之间有一个短暂窗口；如果发送方在这段时间撤回，
 * 撤回先记录到 pending 集合，持久化消费者插入后会检查并删除该行、跳过投递。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PendingRecallServiceImpl implements PendingRecallService {

    private static final String KEY = "im:private:recall:pending";
    private static final Duration TTL = Duration.ofSeconds(60);

    /**
     * 整批「判定 + 移除」：单次 EVAL 内完成 N 条 SISMEMBER，命中即 SREM。
     * 一次网络往返替代 N 次 SREM，且判定与移除在同一脚本内原子完成，
     * 与原来的单条 consumeIfPending 语义一致（先消费再删除，删除失败由调用方重新 mark）。
     */
    @SuppressWarnings("rawtypes")
    private static final DefaultRedisScript<List> FILTER_SCRIPT = new DefaultRedisScript<>(
            "local hits={}\n" +
            "for i=1,#ARGV do\n" +
            "  if redis.call('SISMEMBER', KEYS[1], ARGV[i]) == 1 then\n" +
            "    redis.call('SREM', KEYS[1], ARGV[i])\n" +
            "    hits[#hits+1]=ARGV[i]\n" +
            "  end\n" +
            "end\n" +
            "return hits", List.class);

    private final StringRedisTemplate redisTemplate;

    /** 登记待撤回消息。 */
    @Override
    public void mark(long messageId) {
        try {
            redisTemplate.opsForSet().add(KEY, String.valueOf(messageId));
            redisTemplate.expire(KEY, TTL);
        } catch (Exception e) {
            log.warn("记录待撤回消息失败: messageId={}, error={}", messageId, e.getMessage());
        }
    }

    /** 整批判定待撤回：一次 Redis 往返，命中消息同时从集合移除。 */
    @SuppressWarnings("unchecked")
    @Override
    public Set<Long> filterPending(Collection<Long> messageIds) {
        Set<Long> hits = new LinkedHashSet<>();
        if (messageIds == null || messageIds.isEmpty()) {
            return hits;
        }
        List<String> args = new ArrayList<>(messageIds.size());
        for (Long messageId : messageIds) {
            if (messageId != null) {
                args.add(String.valueOf(messageId));
            }
        }
        if (args.isEmpty()) {
            return hits;
        }
        try {
            List<Object> result = (List<Object>) redisTemplate.execute(
                    FILTER_SCRIPT, List.of(KEY), args.toArray());
            if (result != null) {
                for (Object id : result) {
                    Long messageId = parseLong(id);
                    if (messageId != null) {
                        hits.add(messageId);
                    }
                }
            }
        } catch (Exception e) {
            // 与单条版本保持一致的降级语义：读不到 pending 就按未撤回放行
            log.warn("批量检查待撤回消息失败，整批放行: size={}, error={}", args.size(), e.getMessage());
            hits.clear();
        }
        return hits;
    }

    private Long parseLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.valueOf(Objects.toString(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
