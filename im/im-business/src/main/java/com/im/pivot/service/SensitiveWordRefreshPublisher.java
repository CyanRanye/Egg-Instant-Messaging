package com.im.pivot.service;

import com.im.pivot.config.NodeIdentity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 敏感词词表变更发布器
 * 管理端写入数据库后广播到所有业务节点，各节点收到后从数据库重建本地自动机。
 * 发布失败只降级为“其它节点等待周期性对齐”，不影响本节点已经生效的词表。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SensitiveWordRefreshPublisher {
    /** 词表刷新频道（与用户/群聊广播频道命名空间隔离） */
    public static final String CHANNEL = "im:sensitive:word:refresh";

    private final RedisTemplate<String, Object> redisTemplate;
    private final NodeIdentity nodeIdentity;

    /**
     * 广播敏感词刷新事件
     */
    public void publish(long version) {
        String payload = version + ":" + nodeIdentity.getNodeId();
        try {
            redisTemplate.convertAndSend(CHANNEL, payload);
            log.info("[敏感词] 已广播词表刷新通知 version={} node={}", version, nodeIdentity.getNodeId());
        } catch (Exception e) {
            log.warn("[敏感词] 广播词表刷新通知失败，其它节点将在周期性对齐时生效: {}", e.getMessage());
        }
    }
}
