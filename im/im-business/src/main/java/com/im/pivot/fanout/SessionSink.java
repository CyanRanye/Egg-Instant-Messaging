package com.im.pivot.fanout;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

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
 */
@Slf4j
final class SessionSink {

    private final WebSocketSession session;
    private final BlockingQueue<TextMessage> queue;
    private final int maxDropsBeforeClose;

    /** 该连接当前订阅的扇出频道：world / group:{id} / live:{roomId} / lts:chan:{name} / lts:lobby */
    private final Set<String> channels = ConcurrentHashMap.newKeySet();

    /** 是否已被投递到 WorldFanoutEngine 的 readyQueue，避免同一连接被重复排队 */
    private final AtomicBoolean scheduled = new AtomicBoolean(false);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicBoolean closeRequested = new AtomicBoolean(false);
    private final AtomicLong dropped = new AtomicLong();

    SessionSink(WebSocketSession session, int queueCapacity, int maxDropsBeforeClose) {
        this.session = session;
        this.queue = new ArrayBlockingQueue<>(queueCapacity);
        this.maxDropsBeforeClose = maxDropsBeforeClose;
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
    boolean offer(TextMessage message) {
        if (closed.get() || closeRequested.get()) {
            return false;
        }
        if (!queue.offer(message)) {
            TextMessage droppedMessage = queue.poll();
            if (droppedMessage != null) {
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
            if (!queue.offer(message)) {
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
    int offerAll(java.util.List<TextMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return 0;
        }
        if (closed.get() || closeRequested.get()) {
            return 0;
        }
        int accepted = 0;
        for (TextMessage message : messages) {
            if (!offer(message)) {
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
     * 由 worker 调用，最多发送 batchSize 条后让出，保证多个连接之间的公平性。
     */
    void drainBatch(int batchSize) {
        for (int i = 0; i < batchSize; i++) {
            if (closed.get() || closeRequested.get()) {
                return;
            }
            TextMessage message = queue.poll();
            if (message == null) {
                return;
            }
            try {
                // Tomcat/Spring 的 WebSocketSession 不保证并发发送安全，串行化写同一连接
                synchronized (session) {
                    session.sendMessage(message);
                }
            } catch (Exception e) {
                log.warn("消息发送失败，关闭会话: session={}, error={}", id(), e.getMessage());
                closeSlowly();
                return;
            }
        }
    }

    /**
     * 慢客户端或发送失败时关闭连接。由 worker/关闭任务调用，避免阻塞广播线程。
     */
    void closeSlowly() {
        if (closed.compareAndSet(false, true)) {
            queue.clear();
            try {
                // 与 drainBatch 的 sendMessage 串行化，避免并发写/关闭同一连接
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
