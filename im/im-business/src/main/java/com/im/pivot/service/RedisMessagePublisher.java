package com.im.pivot.service;

import com.im.pivot.config.NodeIdentity;
import com.im.pivot.model.CrossNodeMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Redis 消息发布器
 */
@Service
@RequiredArgsConstructor
public class RedisMessagePublisher {
    private static final String CHANNEL_PREFIX = "websocket:cross-node";
    private final RedisTemplate<String, Object> redisTemplate;
    private final NodeIdentity nodeIdentity;

    public void publishBroadcast(String handlerType, String messagePayload) {
        publish(handlerType, null, null, messagePayload);
    }

    public void publishToUser(String handlerType, String targetUser, String messagePayload) {
        publish(handlerType, targetUser, null, messagePayload);
    }

    public void publishToGroup(String handlerType, String targetGroup, String messagePayload) {
        publish(handlerType, null, targetGroup, messagePayload);
    }

    private void publish(String handlerType, String targetUser, String targetGroup, String messagePayload) {
        CrossNodeMessage msg = new CrossNodeMessage(
                nodeIdentity.getNodeId(),
                handlerType,
                targetUser,
                targetGroup,
                messagePayload
        );
        String channel = CHANNEL_PREFIX + ":" + handlerType;
        redisTemplate.convertAndSend(channel, msg);
    }
}