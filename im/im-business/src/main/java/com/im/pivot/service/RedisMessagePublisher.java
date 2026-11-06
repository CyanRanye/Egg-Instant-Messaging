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
     * 直播间跨节点发布执行器：按房间哈希分片。
     *
     * <p>弹幕合批后每个房间 20 帧/秒，如果和世界频道共用同一条发布线程，
     * 房间一多（上百个）单线程就成瓶颈，还会让不同房间互相排队。
     * 这里用「分片 + 每片单线程」：同一房间固定落在同一条线程上，房间内帧序不乱，
     * 不同房间之间并行。</p>
     */
    private static final int GROUP_PUBLISH_SHARDS = 4;
    private final ExecutorService[] groupPublishers = buildGroupPublishers();

    /**
     * 单个用户跨节点投递的执行器（匿名匹配等场景）。
     *
     * <p>WS 处理线程里同步 {@code convertAndSend} 会被 Redis RTT 直接拖住；
     * 这里同样用「单线程 + 有界队列」：单线程保证同一目标的消息顺序，
     * 队列满时丢弃最旧任务——匹配指令本身允许在极端洪峰下牺牲最旧的那条。</p>
     */
    private final ExecutorService userExecutor = new ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1024),
            Thread.ofVirtual().name("redis-user-publish-").factory(),
            new ThreadPoolExecutor.DiscardOldestPolicy());

    private static ExecutorService[] buildGroupPublishers() {
        ExecutorService[] publishers = new ExecutorService[GROUP_PUBLISH_SHARDS];
        for (int i = 0; i < GROUP_PUBLISH_SHARDS; i++) {
            publishers[i] = new ThreadPoolExecutor(
                    1, 1, 0L, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(2048),
                    Thread.ofVirtual().name("redis-group-publish-" + i + "-").factory(),
                    new ThreadPoolExecutor.DiscardOldestPolicy());
        }
        return publishers;
    }

    private ExecutorService groupExecutor(String targetGroup) {
        return groupPublishers[Math.floorMod(targetGroup == null ? 0 : targetGroup.hashCode(), groupPublishers.length)];
    }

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
     * 异步投递消息给指定群。
     *
     * <p>直播弹幕按帧发布（每 50ms 一次）后，如果仍在合批线程里同步 {@code convertAndSend}，
     * 一次 Redis 抖动就会拖住所有房间的帧。这里复用单线程有界队列执行器：
     * 单线程保证同节点发布顺序，队列满则丢最旧任务——弹幕帧本身就是可丢弃的。</p>
     */
    public void publishToGroupAsync(String handlerType, String targetGroup, String messagePayload) {
        try {
            groupExecutor(targetGroup).execute(() -> {
                try {
                    publishToGroup(handlerType, targetGroup, messagePayload);
                } catch (Exception e) {
                    log.warn("Redis 跨节点群组广播失败: handlerType={}, group={}, error={}",
                            handlerType, targetGroup, e.getMessage());
                }
            });
        } catch (RejectedExecutionException e) {
            log.warn("Redis 跨节点群组广播任务被拒绝，发布器可能正在关闭: handlerType={}", handlerType);
        }
    }

    /**
     * 异步投递消息给指定用户（匿名匹配等 WS 场景）。
     *
     * <p>不在调用线程里等 Redis：任务进有界单线程队列后立即返回，
     * 同一目标的多条指令保持提交顺序；队列满时丢最旧任务并只记日志，不抛异常。</p>
     */
    public void publishToUserAsync(String handlerType, String targetUser, String messagePayload) {
        try {
            userExecutor.execute(() -> {
                try {
                    publishToUser(handlerType, targetUser, messagePayload);
                } catch (Exception e) {
                    log.warn("Redis 跨节点用户投递失败: handlerType={}, user={}, error={}",
                            handlerType, targetUser, e.getMessage());
                }
            });
        } catch (RejectedExecutionException e) {
            log.warn("Redis 跨节点用户投递任务被拒绝，发布器可能正在关闭: handlerType={}, user={}",
                    handlerType, targetUser);
        }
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
        userExecutor.shutdownNow();
        for (ExecutorService publisher : groupPublishers) {
            publisher.shutdownNow();
        }
    }
}