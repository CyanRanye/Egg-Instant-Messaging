package com.im.pivot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/**
 * 密聊事件按「接收方所在节点」定向投递。
 *
 * <p>与私聊共用同一套思路但用独立频道，避免串频道：查 UserNodeRegistry 的 secret 命名空间，
 * publish 到 {@code im:secret:node:{nodeId}}，目标节点的 SecretChatNodeSubscriber 只处理本节点用户。
 * 密聊不落库、不重试：用户不在线就丢弃，这正是「离线无法发起/接收」的语义。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SecretChatDeliveryPublisher {

    public static final String NODE_CHANNEL_PREFIX = "im:secret:node:";
    public static final String NAMESPACE = UserNodeRegistry.NAMESPACE_SECRET;

    private final StringRedisTemplate redisTemplate;
    private final UserNodeRegistry userNodeRegistry;
    private final ObjectMapper objectMapper;

    /** 向目标用户投递一帧；目标不在密聊在线表则静默丢弃。 */
    public void publish(String targetUser, Map<String, Object> payload) {
        if (targetUser == null || targetUser.isBlank() || payload == null) {
            return;
        }
        String nodeId = userNodeRegistry.lookup(NAMESPACE, targetUser);
        if (nodeId == null || nodeId.isBlank()) {
            return;
        }
        Map<String, Object> event = new HashMap<>();
        event.put("targetUser", targetUser);
        event.put("payload", payload);
        try {
            redisTemplate.convertAndSend(NODE_CHANNEL_PREFIX + nodeId, objectMapper.writeValueAsString(event));
        } catch (Exception e) {
            log.warn("密聊事件投递失败: node={}, target={}, error={}", nodeId, targetUser, e.getMessage());
        }
    }
}
