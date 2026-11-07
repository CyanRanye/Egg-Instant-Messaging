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
import java.util.concurrent.atomic.AtomicInteger;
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
    /** 每个频道里「不支持合批帧」的连接数；为 0 才允许整频道合批 */
    private final ConcurrentHashMap<String, AtomicInteger> channelOptOut = new ConcurrentHashMap<>();
    /** 合批统计：合批帧总数、被装进合批帧的消息数、因存在老连接而退回逐条发送的次数 */
    private final AtomicLong batchedFrames = new AtomicLong();
    private final AtomicLong batchedMessages = new AtomicLong();
    private final AtomicLong batchFallbacks = new AtomicLong();
    /** 其中由 MQ 一窗消息在入口直接合成的帧数（群聊） */
    private final AtomicLong entryBatchedFrames = new AtomicLong();
    /** 其中由出队合并产生的帧数（世界频道，以及入口未合批的群聊消息） */
    private final AtomicLong drainBatchedFrames = new AtomicLong();
    private volatile boolean frameBatchEnabled = true;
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
     * 合批总开关：关闭后所有频道按逐条帧发送。
     *
     * <p>开启时，合批发生在两个位置，都不引入等待：</p>
     * <ul>
     *   <li><b>入队前</b>：群聊一窗（最多 32 条）在入口直接合成一帧，帧数 N → 1；</li>
     *   <li><b>出队时（仅世界频道）</b>：worker 一次取出多条后，把同频道连续的消息合成一帧，
     *       只合并“已经在队列里”的消息，队列空时依旧逐条写。</li>
     * </ul>
     */
    @Autowired
    void configureFrameBatch(@Value("${ws.fanout.frame-batch-enabled}") boolean enabled) {
        this.frameBatchEnabled = enabled;
    }

    /**
     * 直播频道队列容量由配置覆盖：构造完成后再注入，
     * 避免把「测试用的 batchSize」和「线上新增参数」挤在同一个构造签名里。
     */
    @Autowired
    void configureLiveQueueCapacity(@Value("${ws.live.outbound-queue-capacity}") int capacity) {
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
            if (!sink.frameBatch()) {
                // 频道里只要有一个老客户端，这个频道就不能用合批帧
                channelOptOut.computeIfAbsent(channel, key -> new AtomicInteger()).incrementAndGet();
            }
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
        enqueue(channel, List.of(payload), null, mergeableChannel(channel));
    }

    public void broadcast(String channel, TextMessage message) {
        if (message == null) {
            return;
        }
        enqueue(channel, List.of(message.getPayload()), null, mergeableChannel(channel));
    }

    /** 房间内广播但排除某个 session（例如发送者自己） */
    public void broadcastExcept(String channel, String payload, String excludeSessionId) {
        if (payload == null || payload.isEmpty()) {
            return;
        }
        enqueue(channel, List.of(payload), excludeSessionId, mergeableChannel(channel));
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
        // 整频道都支持合批时，把这一窗消息装进一帧：帧数从 N 降到 1
        if (frameBatchEnabled && payloads.size() > 1) {
            AtomicInteger optOut = channelOptOut.get(channel);
            if (optOut == null || optOut.get() <= 0) {
                String frame = FrameBatchCodec.build(channel, payloads);
                if (frame != null) {
                    batchedFrames.incrementAndGet();
                    entryBatchedFrames.incrementAndGet();
                    batchedMessages.addAndGet(payloads.size());
                    // 已经是合批帧，出队时不再二次包装
                    enqueue(channel, List.of(frame), null, false);
                    return;
                }
            } else {
                batchFallbacks.incrementAndGet();
            }
        }
        List<String> bodies = new ArrayList<>(payloads.size());
        for (String payload : payloads) {
            if (payload != null && !payload.isEmpty()) {
                bodies.add(payload);
            }
        }
        if (bodies.isEmpty()) {
            return;
        }
        // 入口没合批（频道里有老连接）：仍标注可合并，让支持合批的连接在出队时自己合并
        enqueue(channel, bodies, null, mergeableChannel(channel));
    }

    /**
     * 出队合并只对世界频道开放。
     *
     * <p>世界频道是「一条消息一次 broadcast」，没有天然窗口，靠出队侧把已经在队列里的
     * 消息按连接合并；群聊的合批在入口完成（MQ 一窗直接合成一帧），出队不再动它——
     * 两个通道各用一种合批位置，行为可预期。直播频道下发的是预合批的
     * {@code chat_batch} / {@code danmaku_batch}，再套一层会让客户端拿到嵌套的批中批；
     * 控制消息与历史补发同理。这些频道一律不可合并。</p>
     */
    private static boolean mergeableChannel(String channel) {
        return WORLD_CHANNEL.equals(channel);
    }

    /** 用于控制消息/历史消息补发，直接进入该连接的有界队列 */
    public void sendTo(WebSocketSession session, TextMessage message) {
        SessionSink sink = sinks.get(session.getId());
        if (sink != null) {
            // 控制消息/历史补发不参与合批：它们本身可能是批帧，且要求逐条即时下发
            deliver(sink, List.of(new SessionSink.Slot(null, message.getPayload(), false)));
        }
    }

    private void enqueue(String channel, List<String> payloads, String excludeSessionId, boolean mergeable) {
        FanoutTask task = FanoutTask.of(channel, payloads, excludeSessionId, mergeable);
        if (task.slots().isEmpty()) {
            return;
        }
        // 只投递给“本分片确实订阅了该频道”的分片：多房间场景下能省掉大量无意义入队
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

    /** 一次把一个任务里的多条消息写入某个连接的有界队列，返回实际入队条数 */
    private void deliver(SessionSink sink, List<SessionSink.Slot> slots) {
        if (sink.isClosed() || sink.isCloseRequested()) {
            return;
        }
        int accepted = sink.offerAll(slots);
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
            if (channelSinks.remove(sink) && !sink.frameBatch()) {
                AtomicInteger counter = channelOptOut.get(channel);
                if (counter != null && counter.decrementAndGet() <= 0) {
                    channelOptOut.remove(channel, counter);
                }
            }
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
                deliver(sink, task.slots());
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
                SessionSink.DrainResult result = sink.drainBatch(batchSize, frameBatchEnabled);
                if (result.mergedFrames() > 0) {
                    // 合批发生在出队侧，帧数在这里才真正减少
                    batchedFrames.addAndGet(result.mergedFrames());
                    drainBatchedFrames.addAndGet(result.mergedFrames());
                    batchedMessages.addAndGet(result.mergedMessages());
                }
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
        result.put("frameBatchEnabled", frameBatchEnabled);
        result.put("batchedFrames", batchedFrames.get());
        result.put("batchedMessages", batchedMessages.get());
        result.put("entryBatchedFrames", entryBatchedFrames.get());
        result.put("drainBatchedFrames", drainBatchedFrames.get());
        result.put("batchFallbacks", batchFallbacks.get());
        long optOutTotal = 0;
        for (AtomicInteger counter : channelOptOut.values()) {
            optOutTotal += Math.max(0, counter.get());
        }
        result.put("channelsWithoutBatch", optOutTotal);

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

    /**
     * 一条待扇出的消息批次：频道 + 已打上频道/可合并标记的槽位 + 可选的排除 session。
     *
     * <p>槽位列表在入队时就构建好，同一任务投递给所有连接时共享，避免“消息 × 连接”
     * 次数的重复构造。</p>
     */
    private record FanoutTask(String channel, List<SessionSink.Slot> slots, String excludeSessionId) {

        static FanoutTask of(String channel, List<String> payloads, String excludeSessionId, boolean mergeable) {
            List<SessionSink.Slot> slots = new ArrayList<>(payloads.size());
            for (String payload : payloads) {
                if (payload != null && !payload.isEmpty()) {
                    slots.add(new SessionSink.Slot(channel, payload, mergeable));
                }
            }
            return new FanoutTask(channel, List.copyOf(slots), excludeSessionId);
        }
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
