package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import java.time.Duration;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 私聊消息幂等标记（消费端去重）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MsgDedupServiceImpl implements MsgDedupService {

    private static final String KEY_PREFIX = "im:pmsg:done:";
    /** 必须覆盖 MQ 最大重试时间窗（16 次递增延迟约数小时），48h 留足余量 */
    private static final Duration TTL = Duration.ofHours(48);

    /** 批量 SETEX：一条 EVAL 写完整批标记，返回写入条数 */
    private static final org.springframework.data.redis.core.script.DefaultRedisScript<Long> MARK_SCRIPT =
            new org.springframework.data.redis.core.script.DefaultRedisScript<>(
                    "local n=0\n" +
                    "for i=1,#KEYS do\n" +
                    "  redis.call('SETEX', KEYS[i], ARGV[1], '1')\n" +
                    "  n=n+1\n" +
                    "end\n" +
                    "return n", Long.class);

    private final StringRedisTemplate redisTemplate;

    /** 返回集合中「尚未处理过」的 clientId；已处理过的（重投消息）不在此集合内。 */
    @Override
    public Set<String> filterProcessed(Collection<String> clientIds) {
        Set<String> processed = new HashSet<>();
        if (clientIds == null || clientIds.isEmpty()) {
            return processed;
        }
        try {
            /**
             * 一次 MGET 完成全部查询：返回值与入参严格同序、null 表示不存在，
             * 语义确定。（用 pipeline 批量 EXISTS 时，结果 List 与命令
             * 数量不保证一一对应，索引错位会把未处理的消息误判为已处理、整批剔除。）
             */
            List<String> keys = clientIds.stream().map(id -> KEY_PREFIX + id).toList();
            List<String> values = redisTemplate.opsForValue().multiGet(keys);
            if (values != null) {
                int i = 0;
                for (String clientId : clientIds) {
                    if (i < values.size() && values.get(i) != null) {
                        processed.add(clientId);
                    }
                    i++;
                }
            }
        } catch (Exception e) {
            log.warn("幂等标记查询失败，全量放行: {}", e.getMessage());
        }
        return processed;
    }

    /** 批量记录消息处理标记。 */
    @Override
    public void markProcessed(Collection<String> clientIds) {
        if (clientIds == null || clientIds.isEmpty()) {
            return;
        }
        try {
            List<String> keys = clientIds.stream().map(id -> KEY_PREFIX + id).toList();
            redisTemplate.execute(MARK_SCRIPT, keys, String.valueOf(TTL.toSeconds()));
        } catch (DataAccessException | IllegalStateException e) {
            /**
             * 标记失败只影响下一次重投的去重（会走小表/前端去重兜底），不抛出
             */
            log.warn("幂等标记写入失败: {}", e.getMessage());
        }
    }
}
