package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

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

    /** 返回 true 表示该消息在落库前已被撤回。 */
    @Override
    public boolean consumeIfPending(long messageId) {
        try {
            Long removed = redisTemplate.opsForSet().remove(KEY, String.valueOf(messageId));
            return removed != null && removed > 0;
        } catch (Exception e) {
            log.warn("检查待撤回消息失败: messageId={}, error={}", messageId, e.getMessage());
            return false;
        }
    }
}
