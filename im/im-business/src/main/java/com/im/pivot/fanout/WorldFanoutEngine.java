package com.im.pivot.fanout;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 通用 WebSocket 扇出引擎
 *
 * 设计要点：
 * 1. 每个连接一个 {@link SessionSink}，有界队列 + 丢弃策略，广播线程只做非阻塞 offer；
 * 2. 连接按 sessionId 哈希分片，每个分片一个队列 + 一个 dispatcher，
 *    把 O(N) 的“遍历连接入队”拆到多个线程；
 * 3. 频道隔离：world / group:{id} / live:{roomId} / lts:chan:{name} / lts:lobby，
 *    一条频道消息只投递给该频道的连接，不会串到其他房间；
 * 4. 固定数量的虚拟线程 worker 从 readyQueue 取连接，串行 drain 该连接的发送队列；
 * 5. 慢客户端只会阻塞一个 worker，且队列溢出后会关闭该连接，不影响其他连接。

 */
@Slf4j
@Component
public class WorldFanoutEngine {

    /** 世界频道默认频道名，供不带频道参数的 register/broadcast 使用 */
    public static final String WORLD_CHANNEL = "world";

    private static final int DEFAULT_BATCH_SIZE = 32;
    private static final int SHARD_QUEUE_CAPACITY = 4096;

    private final ConcurrentHashMap<String, SessionSink> sinks = new ConcurrentHashMap<>();
    private final BlockingQueue<SessionSink> readyQueue = new LinkedBlockingQueue<>();
    private final Shard[] shards;
    private final ExecutorService workers;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicLong deliveredFrames = new AtomicLong();
    private final int queueCapacity;
    private final int maxDropsBeforeClose;
    private final int batchSize;
    /**
     * 直播频道（{@code live:{roomId}}）专用的队列容量。
     */
    private volatile int liveQueueCapacity;

    @Autowired
    public WorldFanoutEngine(
            @Value("${ws.world.outbound-queue-capacity:64}") int queueCapacity,
            @Value("${ws.world.max-drops-before-close:500}") int maxDropsBeforeClose,
            @Value("${ws.world.fanout-workers:128}") int workerCount,
            @Value("${ws.world.fanout-shards:16}") int shardCount) {
        this(queueCapacity, maxDropsBeforeClose, workerCount, DEFAULT_BATCH_SIZE, shardCount, queueCapacity);
    }

    /** 供测试使用，可控制分片数、worker 数和 batchSize */
    WorldFanoutEngine(int queueCapacity, int maxDropsBeforeClose,
                      int workerCount, int batchSize, int shardCount) {
        this(queueCapacity, maxDropsBeforeClose, workerCount, batchSize, shardCount, queueCapacity);
    }

    WorldFanoutEngine(int queueCapacity, int maxDropsBeforeClose,
                      int workerCount, int batchSize, int shardCount, int liveQueueCapacity) {
        this.queueCapacity = Math.max(1, queueCapacity);
        this.maxDropsBeforeClose = Math.max(1, maxDropsBeforeClose);
        this.batchSize = Math.max(1, batchSize);
        this.liveQueueCapacity = Math.max(1, liveQueueCapacity);

        int actualShards = Math.max(1, shardCount);
        this.shards = new Shard[actualShards];
        for (int i = 0; i < actualShards; i++) {
            this.shards[i] = new Shard("ws-fanout-shard-" + i, SHARD_QUEUE_CAPACITY);
        }

        this.workers = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name("ws-fanout-", 0).factory());

        // 每个分片一个 dispatcher：把“一条频道消息投递到本分片连接”并行化
        for (Shard shard : shards) {
            workers.execute(() -> shardLoop(shard));
        }
        // 固定 worker 池负责真正的 socket 写
        for (int i = 0; i < Math.max(1, workerCount); i++) {
            workers.execute(this::workerLoop);
        }
    }

    /**
     * 直播频道队列容量由配置覆盖：构造完成后再注入，
     * 避免把「测试用的 batchSize」和「线上新增参数」挤在同一个构造签名里。
     */
    @Autowired
    void configureLiveQueueCapacity(@Value("${ws.live.outbound-queue-capacity:4}") int capacity) {
        this.liveQueueCapacity = Math.max(1, capacity);
    }

    /** 注册到世界频道 */
    public void register(WebSocketSession session) {
        register(session, WORLD_CHANNEL);
    }

    public void register(WebSocketSession session, String channel) {
        String sessionId = session.getId();
        SessionSink sink = sinks.get(sessionId);
        if (sink == null || sink.isClosed()) {
            if (sink != null) {
                sinks.remove(sessionId, sink);
                removeFromChannels(sink);
            }
            sink = new SessionSink(session, capacityFor(channel), maxDropsBeforeClose);
            sinks.put(sessionId, sink);
        }

        if (sink.channels().add(channel)) {
            shardFor(sessionId)
                    .channelSinks
                    .computeIfAbsent(channel, key -> ConcurrentHashMap.newKeySet())
                    .add(sink);
        }
    }

    /** 移除该连接的所有频道 */
    public void unregister(String sessionId) {
        unregisterAll(sessionId);
    }

    /** 只退订某个频道，连接仍保留在其他频道（例如 lts:lobby） */
    public void unregister(String sessionId, String channel) {
        SessionSink sink = sinks.get(sessionId);
        if (sink == null) {
            return;
        }
        sink.channels().remove(channel);
        removeFromShardChannel(sink, channel);
        if (sink.channels().isEmpty()) {
            sinks.remove(sessionId, sink);
            sink.terminate();
        }
    }

    /** 连接关闭时调用：退订所有频道并移除 sink */
    public void unregisterAll(String sessionId) {
        SessionSink sink = sinks.remove(sessionId);
        if (sink != null) {
            removeFromChannels(sink);
            sink.terminate();
        }
    }

    /** 广播到世界频道 */
    public void broadcast(String payload) {
        broadcast(WORLD_CHANNEL, payload);
    }

    /** 广播到世界频道 */
    public void broadcast(TextMessage message) {
        broadcast(WORLD_CHANNEL, message);
    }

    /** 广播一条已序列化好的消息，TextMessage 只创建一次，频道内连接共享 */
    public void broadcast(String channel, String payload) {
        if (payload == null || payload.isEmpty()) {
            return;
        }
        enqueue(channel, List.of(new TextMessage(payload)), null);
    }

    public void broadcast(String channel, TextMessage message) {
        if (message == null) {
            return;
        }
        enqueue(channel, List.of(message), null);
    }

    /** 房间内广播但排除某个 session（例如发送者自己） */
    public void broadcastExcept(String channel, String payload, String excludeSessionId) {
        if (payload == null || payload.isEmpty()) {
            return;
        }
        enqueue(channel, List.of(new TextMessage(payload)), excludeSessionId);
    }

    /**
     * 批量广播同一频道的多条消息。
     *
     * <p>与逐条调用 {@link #broadcast(String, String)} 相比，连接集合只遍历一次、
     * 每个连接只做一次入队判定，把“N 条消息 × M 个连接”的 N 次遍历压缩成 1 次 ——
     * 这是群聊扇出消费者批量化后最直接的收益点。</p>
     *
     * @param payloads 已序列化好的消息体，按发生顺序投递给每个连接
     */
    public void broadcastBatch(String channel, List<String> payloads) {
        if (channel == null || payloads == null || payloads.isEmpty()) {
            return;
        }
        List<TextMessage> messages = new ArrayList<>(payloads.size());
        for (String payload : payloads) {
            if (payload != null && !payload.isEmpty()) {
                messages.add(new TextMessage(payload));
            }
        }
        if (messages.isEmpty()) {
            return;
        }
        enqueue(channel, messages, null);
    }

    /** 用于控制消息/历史消息补发，直接进入该连接的有界队列 */
    public void sendTo(WebSocketSession session, TextMessage message) {
        SessionSink sink = sinks.get(session.getId());
        if (sink != null) {
            deliver(sink, List.of(message));
        }
    }

    private void enqueue(String channel, List<TextMessage> messages, String excludeSessionId) {
        // 只投递给“本分片确实订阅了该频道”的分片：多房间场景下能省掉大量无意义入队
        FanoutTask task = new FanoutTask(channel, List.copyOf(messages), excludeSessionId);
        for (Shard shard : shards) {
            if (!shard.channelSinks.containsKey(channel)) {
                continue;
            }
            if (!shard.queue.offer(task)) {
                // 分片队列积压：丢弃最旧任务，保护内存
                shard.queue.poll();
                shard.queue.offer(task);
                long dropped = shard.dropped.incrementAndGet();
                if (dropped == 1 || dropped % 100 == 0) {
                    log.warn("扇出分片队列积压，丢弃最旧消息: shard={}, channel={}, dropped={}",
                            shard.name, channel, dropped);
                }
            }
        }
    }

    private Shard shardFor(String sessionId) {
        return shards[Math.floorMod(sessionId.hashCode(), shards.length)];
    }

    /** 直播频道用更浅的队列（帧级消息，允许丢弃迟到帧），其余频道沿用默认容量 */
    private int capacityFor(String channel) {
        return channel != null && channel.startsWith("live:") ? liveQueueCapacity : queueCapacity;
    }

    /** 一次把一批消息写入某个连接的有界队列，返回实际入队条数 */
    private void deliver(SessionSink sink, List<TextMessage> messages) {
        if (sink.isClosed() || sink.isCloseRequested()) {
            return;
        }
        int accepted = sink.offerAll(messages);
        if (accepted > 0) {
            deliveredFrames.addAndGet(accepted);
        }
        if (sink.isCloseRequested()) {
            closeAsync(sink);
            return;
        }
        if (accepted > 0 && sink.markScheduled()) {
            readyQueue.offer(sink);
        }
    }

    private void closeAsync(SessionSink sink) {
        sinks.remove(sink.id(), sink);
        removeFromChannels(sink);
        try {
            workers.execute(sink::closeSlowly);
        } catch (RejectedExecutionException e) {
            // 引擎已关闭，直接在当前线程关闭，避免连接悬挂
            sink.closeSlowly();
        }
    }

    private void removeFromChannels(SessionSink sink) {
        for (String channel : sink.channels()) {
            removeFromShardChannel(sink, channel);
        }
        sink.channels().clear();
    }

    private void removeFromShardChannel(SessionSink sink, String channel) {
        Shard shard = shardFor(sink.id());
        Set<SessionSink> channelSinks = shard.channelSinks.get(channel);
        if (channelSinks != null) {
            channelSinks.remove(sink);
            if (channelSinks.isEmpty()) {
                shard.channelSinks.remove(channel, channelSinks);
            }
        }
    }

    private void shardLoop(Shard shard) {
        while (running.get()) {
            FanoutTask task;
            try {
                task = shard.queue.take();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }

            Set<SessionSink> channelSinks = shard.channelSinks.get(task.channel);
            if (channelSinks == null || channelSinks.isEmpty()) {
                continue;
            }
            for (SessionSink sink : channelSinks) {
                if (task.excludeSessionId != null && task.excludeSessionId.equals(sink.id())) {
                    continue;
                }
                deliver(sink, task.messages);
            }
        }
    }

    private void workerLoop() {
        while (running.get()) {
            SessionSink sink;
            try {
                sink = readyQueue.take();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }

            try {
                sink.drainBatch(batchSize);
            } catch (Exception e) {
                log.warn("WebSocket 扇出 worker 异常: session={}, error={}", sink.id(), e.getMessage());
                sink.closeSlowly();
            }

            if (sink.isClosed() || sink.isCloseRequested()) {
                sinks.remove(sink.id(), sink);
                removeFromChannels(sink);
                if (sink.isCloseRequested() && !sink.isClosed()) {
                    sink.closeSlowly();
                }
                continue;
            }

            if (!sink.isEmpty()) {
                // 本批发完后还有积压，重新排队，让其他连接也有机会被处理
                readyQueue.offer(sink);
            } else {
                sink.clearScheduled();
                // 防止 clearScheduled 与生产者 offer 并发导致丢唤醒
                if (!sink.isEmpty() && sink.markScheduled()) {
                    readyQueue.offer(sink);
                }
            }
        }
    }

    public int size() {
        return sinks.size();
    }

    /** 某个频道当前订阅的连接数（测试/监控用） */
    public int channelSize(String channel) {
        int total = 0;
        for (Shard shard : shards) {
            Set<SessionSink> channelSinks = shard.channelSinks.get(channel);
            if (channelSinks != null) {
                total += channelSinks.size();
            }
        }
        return total;
    }

    /**
     * 扇出引擎运行指标。
     *
     * <p>压测时关注：{@code sinkFramesDropped} 涨说明客户端消费不过来（发送队列溢出），
     * {@code shardTasksDropped} 涨说明 dispatcher 追不上生产（分片队列溢出），
     * 两者都为 0 时才算扇出链路健康。</p>
     */
    public Map<String, Object> stats() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sinks", sinks.size());
        result.put("deliveredFrames", deliveredFrames.get());
        result.put("readyQueueDepth", readyQueue.size());
        result.put("liveQueueCapacity", liveQueueCapacity);

        long shardTasksDropped = 0;
        for (Shard shard : shards) {
            shardTasksDropped += shard.dropped.get();
        }
        result.put("shardTasksDropped", shardTasksDropped);

        long sinkFramesDropped = 0;
        for (SessionSink sink : sinks.values()) {
            sinkFramesDropped += sink.droppedCount();
        }
        result.put("sinkFramesDropped", sinkFramesDropped);

        Map<String, Integer> channels = new TreeMap<>();
        for (Shard shard : shards) {
            shard.channelSinks.forEach(
                    (channel, set) -> channels.merge(channel, set.size(), Integer::sum));
        }
        result.put("channels", channels);
        return result;
    }

    @PreDestroy
    public void shutdown() {
        running.set(false);
        for (SessionSink sink : sinks.values()) {
            sink.terminate();
        }
        sinks.clear();
        for (Shard shard : shards) {
            shard.channelSinks.clear();
            shard.queue.clear();
        }
        readyQueue.clear();
        workers.shutdownNow();
    }

    /** 一条待扇出的消息批次：频道 + 消息列表 + 可选的排除 session */
    private record FanoutTask(String channel, List<TextMessage> messages, String excludeSessionId) {
    }

    /** 一个分片：任务队列 + 各频道的连接集合 */
    private static final class Shard {
        private final String name;
        private final ConcurrentHashMap<String, Set<SessionSink>> channelSinks = new ConcurrentHashMap<>();
        private final BlockingQueue<FanoutTask> queue;
        private final AtomicLong dropped = new AtomicLong();

        private Shard(String name, int queueCapacity) {
            this.name = name;
            this.queue = new ArrayBlockingQueue<>(queueCapacity);
        }
    }
}
