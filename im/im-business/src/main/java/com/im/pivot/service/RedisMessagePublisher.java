package com.im.pivot.service;

import com.im.pivot.config.NodeIdentity;
import com.im.pivot.model.CrossNodeMessage;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Redis 消息发布器
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RedisMessagePublisher {
    private static final String CHANNEL_PREFIX = "websocket:cross-node";
    private final RedisTemplate<String, Object> redisTemplate;
    private final NodeIdentity nodeIdentity;

    /**
     * 世界频道跨节点广播专用异步执行器。
     * 同步 convertAndSend 会阻塞消息处理线程，且 Redis 抖动会反向影响本地广播；
     * 这里用单线程 + 有界队列异步发布：单线程保证同节点内消息顺序，
     * 有界队列在 Redis 长时间不可用时丢弃最旧消息，保护内存。
     */
    private final ExecutorService broadcastExecutor = new ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(4096),
            Thread.ofVirtual().name("redis-world-broadcast-").factory(),
            new ThreadPoolExecutor.DiscardOldestPolicy());

    /**
     * 广播消息到所有节点
     */
    public void publishBroadcast(String handlerType, String messagePayload) {
        publish(handlerType, null, null, messagePayload);
    }

    /**
     * 异步广播：不阻塞调用方，失败不影响本节点已完成的本地扇出。
     */
    public void publishBroadcastAsync(String handlerType, String messagePayload) {
        try {
            broadcastExecutor.execute(() -> {
                try {
                    publishBroadcast(handlerType, messagePayload);
                } catch (Exception e) {
                    log.warn("Redis 跨节点广播失败: handlerType={}, error={}", handlerType, e.getMessage());
                }
            });
        } catch (RejectedExecutionException e) {
            log.warn("Redis 跨节点广播任务被拒绝，发布器可能正在关闭: handlerType={}", handlerType);
        }
    }

    /**
     * 投递消息给指定用户
     */
    public void publishToUser(String handlerType, String targetUser, String messagePayload) {
        publish(handlerType, targetUser, null, messagePayload);
    }

    /**
     * 投递消息给指定群
     */
    public void publishToGroup(String handlerType, String targetGroup, String messagePayload) {
        publish(handlerType, null, targetGroup, messagePayload);
    }

    /**
     * 发布跨节点消息
     */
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

    /**
     * 关闭广播线程池
     */
    @PreDestroy
    public void shutdown() {
        broadcastExecutor.shutdownNow();
    }
}