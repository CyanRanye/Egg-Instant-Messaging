package com.im.pivot.fanout;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 单个 WebSocket 连接的有界发送队列。
 *
 * 世界频道的广播线程只负责 offer，不在广播线程里直接 sendMessage；
 * 真正的 socket 写由 {@link WorldFanoutEngine} 的 worker 池消费。
 * 这样慢客户端只会阻塞自己这一条连接的 drain，不会拖住整轮扇出。
 *
 * <p>合批发生在 <b>出队</b> 这一侧：{@link #drainBatch} 一次从队列里取出多条，
 * 把同一频道、连续的多条消息合成一个 {@code frame_batch} 帧再写。
 * 因此合批不引入任何等待——只合并“已经躺在队列里”的消息，队列空时就是逐条写。</p>
 */
@Slf4j
final class SessionSink {

    /**
     * 队列里的一条待发消息。
     *
     * @param channel   所属频道，出队时按频道分组合并，避免把不同频道串进一个合批帧
     * @param payload   已序列化的完整帧体
     * @param mergeable 是否允许被合批。控制消息、历史补发、以及本身就是合批帧的内容一律 false
     */
    record Slot(String channel, String payload, boolean mergeable) {
    }

    /**
     * 一次 drain 的结果，供引擎累加统计。
     *
     * @param frames         实际写出的帧数
     * @param mergedFrames   其中由合批产生的帧数
     * @param mergedMessages 被装进合批帧的消息条数
     */
    record DrainResult(int frames, int mergedFrames, int mergedMessages) {
        static final DrainResult EMPTY = new DrainResult(0, 0, 0);
    }

    private final WebSocketSession session;
    private final BlockingQueue<Slot> queue;
    private final int maxDropsBeforeClose;

    /** 该连接当前订阅的扇出频道：world / group:{id} / live:{roomId} / lts:chan:{name} / lts:lobby */
    private final Set<String> channels = ConcurrentHashMap.newKeySet();

    /** 是否已被投递到 WorldFanoutEngine 的 readyQueue，避免同一连接被重复排队 */
    private final AtomicBoolean scheduled = new AtomicBoolean(false);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicBoolean closeRequested = new AtomicBoolean(false);
    private final AtomicLong dropped = new AtomicLong();

    /**
     * 该连接是否声明支持合批帧（握手时带 {@code batch=1}）。
     *
     * <p>合批帧把同一频道的多条消息装进一帧下发，能成倍降低帧数；
     * 但老客户端不认识这个帧类型，所以按连接协商，默认不合批。</p>
     */
    private final boolean frameBatch;

    SessionSink(WebSocketSession session, int queueCapacity, int maxDropsBeforeClose) {
        this.session = session;
        this.queue = new ArrayBlockingQueue<>(queueCapacity);
        this.maxDropsBeforeClose = maxDropsBeforeClose;
        Object flag = session.getAttributes() == null ? null : session.getAttributes().get("frameBatch");
        this.frameBatch = Boolean.TRUE.equals(flag) || "true".equals(String.valueOf(flag));
    }

    boolean frameBatch() {
        return frameBatch;
    }

    String id() {
        return session.getId();
    }

    Set<String> channels() {
        return channels;
    }

    /**
     * 非阻塞入队。队列满时丢弃最旧消息，保证客户端能继续收到新消息。
     * 连续丢弃超过阈值后标记 closeRequested，由引擎异步关闭该连接。
     */
    boolean offer(Slot slot) {
        if (closed.get() || closeRequested.get()) {
            return false;
        }
        if (!queue.offer(slot)) {
            Slot droppedSlot = queue.poll();
            if (droppedSlot != null) {
                long totalDropped = dropped.incrementAndGet();
                if (totalDropped == 1 || totalDropped % 100 == 0) {
                    log.warn("发送队列已满，丢弃最旧消息: session={}, dropped={}", id(), totalDropped);
                }
                if (totalDropped >= maxDropsBeforeClose) {
                    closeRequested.set(true);
                    return false;
                }
            }
            // 并发生产者可能抢占了刚空出的位置，这里再尝试一次，失败则丢弃本条
            if (!queue.offer(slot)) {
                long totalDropped = dropped.incrementAndGet();
                if (totalDropped >= maxDropsBeforeClose) {
                    closeRequested.set(true);
                }
                return false;
            }
        }
        return true;
    }

    /**
     * 批量入队：一次投递同一连接的多条消息。
     *
     * <p>先在入口做一次 {@code closed/closeRequested} 判定，之后逐条复用与
     * {@link #offer} 相同的“入队 / 队列满丢最旧”策略；批量入口省掉的是调用方重复判定的成本，
     * 队列满时的逐条丢弃与关闭阈值仍然保留，一旦触发关闭就停止后续入队。</p>
     *
     * @return 实际入队条数
     */
    int offerAll(List<Slot> slots) {
        if (slots == null || slots.isEmpty()) {
            return 0;
        }
        if (closed.get() || closeRequested.get()) {
            return 0;
        }
        int accepted = 0;
        for (Slot slot : slots) {
            if (!offer(slot)) {
                // 队列已请求关闭，后续消息直接跳过，避免无谓的入队/丢弃
                if (closeRequested.get()) {
                    break;
                }
                continue;
            }
            accepted++;
        }
        return accepted;
    }

    /**
     * 标记该 sink 已进入 readyQueue。
     * 返回 true 表示本次是 false -> true 的转换，调用方需要真正入队。
     */
    boolean markScheduled() {
        return !closed.get() && !closeRequested.get() && scheduled.compareAndSet(false, true);
    }

    void clearScheduled() {
        scheduled.set(false);
    }

    boolean isEmpty() {
        return queue.isEmpty();
    }

    /**
     * 由 worker 调用：一次最多取 {@code batchSize} 条，把同频道连续的多条合成一帧写出。
     *
     * <p>合并只作用于“此刻已经在队列里”的消息，不等待、不攒批，所以不会给单条消息
     * 增加任何额外延迟；队列里只有一条时行为与逐条发送完全一致。</p>
     *
     * <p>多个连接之间的公平性靠 {@code batchSize} 保证：一次最多写这么多条就让出。</p>
     *
     * @param mergeEnabled 引擎级合批开关（{@code ws.fanout.frame-batch-enabled}）
     */
    DrainResult drainBatch(int batchSize, boolean mergeEnabled) {
        if (closed.get() || closeRequested.get()) {
            return DrainResult.EMPTY;
        }
        List<Slot> slots = pollSlots(batchSize);
        if (slots.isEmpty()) {
            return DrainResult.EMPTY;
        }

        boolean canMerge = mergeEnabled && frameBatch;
        int frames = 0;
        int mergedFrames = 0;
        int mergedMessages = 0;
        int i = 0;
        while (i < slots.size()) {
            if (closed.get() || closeRequested.get()) {
                break;
            }
            Slot first = slots.get(i);
            int end = i + 1;
            if (canMerge && first.mergeable()) {
                // 只合并同一频道的连续消息，跨频道混装会让客户端拿错处理逻辑
                while (end < slots.size()
                        && slots.get(end).mergeable()
                        && slots.get(end).channel().equals(first.channel())) {
                    end++;
                }
            }
            int count = end - i;
            if (count > 1) {
                List<String> payloads = new ArrayList<>(count);
                for (int k = i; k < end; k++) {
                    payloads.add(slots.get(k).payload());
                }
                String merged = FrameBatchCodec.build(first.channel(), payloads);
                if (merged != null) {
                    if (!write(merged)) {
                        break;
                    }
                    frames++;
                    mergedFrames++;
                    mergedMessages += count;
                    i = end;
                    continue;
                }
                // 有非法 payload（不是 JSON 对象），退回逐条写
            }
            boolean ok = true;
            for (int k = i; k < end; k++) {
                if (!write(slots.get(k).payload())) {
                    ok = false;
                    break;
                }
                frames++;
            }
            i = end;
            if (!ok) {
                break;
            }
        }
        return new DrainResult(frames, mergedFrames, mergedMessages);
    }

    private List<Slot> pollSlots(int batchSize) {
        List<Slot> slots = new ArrayList<>(Math.min(batchSize, 16));
        for (int i = 0; i < batchSize; i++) {
            Slot slot = queue.poll();
            if (slot == null) {
                break;
            }
            slots.add(slot);
        }
        return slots;
    }

    private boolean write(String payload) {
        try {
            // Tomcat/Spring 的 WebSocketSession 不保证并发发送安全，串行化写同一连接
            synchronized (session) {
                session.sendMessage(new TextMessage(payload));
            }
            return true;
        } catch (Exception e) {
            log.warn("消息发送失败，关闭会话: session={}, error={}", id(), e.getMessage());
            closeSlowly();
            return false;
        }
    }

    /**
     * 慢客户端或发送失败时关闭连接。由 worker/关闭任务调用，避免阻塞广播线程。
     */
    void closeSlowly() {
        if (closed.compareAndSet(false, true)) {
            queue.clear();
            try {
                // 与 write 的 sendMessage 串行化，避免并发写/关闭同一连接
                synchronized (session) {
                    session.close(CloseStatus.SERVER_ERROR.withReason("发送队列溢出，客户端消费过慢"));
                }
            } catch (Exception e) {
                log.debug("关闭慢客户端失败: session={}, error={}", id(), e.getMessage());
            }
        }
    }

    /**
     * 正常断开时调用：只停止发送并清空队列，不主动 close（容器正在关闭连接）。
     */
    void terminate() {
        closed.set(true);
        queue.clear();
    }

    boolean isClosed() {
        return closed.get();
    }

    boolean isCloseRequested() {
        return closeRequested.get();
    }

    long droppedCount() {
        return dropped.get();
    }
}
