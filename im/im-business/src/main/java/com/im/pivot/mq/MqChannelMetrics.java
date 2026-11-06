package com.im.pivot.mq;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 单通道发送指标与在途计数。
 *
 * <p>在途用 {@link AtomicInteger} 自增+回滚实现，而不是 {@link java.util.concurrent.Semaphore}：
 * 配额需要随消费 lag 动态升降，信号量无法安全缩容（release 会让许可"长回去"），
 * 而计数器每次准入都读一次当前上限，天然支持运行期调整。</p>
 *
 * <p>指标只做内存计数，不依赖 Micrometer/Actuator；由 {@link MqSendGate} 每 10 秒
 * 采样一次，controller 读取时用"当前累积值 - 60 秒前采样值"算出窗口速率。</p>
 */
public class MqChannelMetrics {

    /** 环形采样深度：6 × 10s = 60s 窗口 */
    private static final int HISTORY_SIZE = 6;

    private final MqChannel channel;
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicLong maxInFlight = new AtomicLong();
    private final LongAdder accepted = new LongAdder();
    private final LongAdder succeeded = new LongAdder();
    private final LongAdder failed = new LongAdder();
    /** 在途闸门拒绝 */
    private final LongAdder rejected = new LongAdder();
    /** 消费 lag 背压拒绝 */
    private final LongAdder throttled = new LongAdder();
    private final MqLatencyHistogram latency = new MqLatencyHistogram();

    /**
     * 许可归还唤醒机制。
     *
     * <p>消费侧允许有限等待，但等待不能用固定粒度轮询（1ms 空转既烧 CPU，
     * 又把单条消息延迟抬到 500ms）。这里用 {@link Condition} 精确唤醒：
     * 名额归还时 {@code signal()}，等待者立刻重新 CAS，抢不到继续等。
     * 用 {@link ReentrantLock} 而不是 {@code synchronized} 监视器，避免虚拟线程 pinning。</p>
     */
    private final ReentrantLock permitLock = new ReentrantLock();
    private final Condition permitAvailable = permitLock.newCondition();
    /** 当前等待者数量：没有等待者时归还路径完全不加锁（高频链路省掉锁开销） */
    private final AtomicInteger waiters = new AtomicInteger();
    /** 等待次数与等待总时长：判断「消费侧等待是否已退化成排队」 */
    private final LongAdder waitCount = new LongAdder();
    private final LongAdder waitNanos = new LongAdder();

    private final ArrayDeque<Cumulative> history = new ArrayDeque<>(HISTORY_SIZE + 1);
    private final long createdAt = System.currentTimeMillis();
    private volatile int permits;

    MqChannelMetrics(MqChannel channel, int permits) {
        this.channel = channel;
        this.permits = permits;
    }

    public MqChannel channel() {
        return channel;
    }

    public int permits() {
        return permits;
    }

    public long inFlight() {
        return inFlight.get();
    }

    // ==================== 埋点入口 ====================

    /**
     * 占一个在途名额（准入）。
     *
     * @param limit 当前生效上限（可能被 lag 背压下调）
     * @return false 表示已达上限
     */
    boolean tryEnter(int limit) {
        while (true) {
            int current = inFlight.get();
            if (current >= limit) {
                return false;
            }
            if (inFlight.compareAndSet(current, current + 1)) {
                accepted.increment();
                int now = current + 1;
                maxInFlight.accumulateAndGet(now, Math::max);
                return true;
            }
        }
    }

    void onSucceeded(long latencyMicros) {
        latency.record(latencyMicros);
        succeeded.increment();
        inFlight.decrementAndGet();
        signalPermit();
    }

    void onFailed(long latencyMicros) {
        latency.record(latencyMicros);
        failed.increment();
        inFlight.decrementAndGet();
        signalPermit();
    }

    /**
     * 等待一个在途名额（最多 {@code nanos} 纳秒）。
     *
     * <p>进入等待前先在锁内复查一次剩余名额，避免「CAS 失败 → 归还恰好发生 → 我们才进锁」
     * 这种丢失唤醒的窗口。</p>
     *
     * @return true 表示等待被中断；调用方需恢复中断标记并结束等待
     */
    boolean awaitPermit(int limit, long nanos) {
        /**
         * 先登记等待者再判定：若归还发生在登记之后，signalPermit 一定能看到并唤醒；
         * 若归还发生在登记之前，锁内复查名额会立刻返回，不会睡死
         */
        waiters.incrementAndGet();
        try {
            permitLock.lock();
            try {
                if (inFlight.get() < limit) {
                    return false;
                }
                waitCount.increment();
                long start = System.nanoTime();
                try {
                    permitAvailable.awaitNanos(nanos);
                    return false;
                } catch (InterruptedException e) {
                    return true;
                } finally {
                    waitNanos.add(System.nanoTime() - start);
                }
            } finally {
                permitLock.unlock();
            }
        } finally {
            waiters.decrementAndGet();
        }
    }

    /** 名额归还后唤醒一个等待者：唤醒者仍需重新 CAS，许可被抢占时继续等待 */
    private void signalPermit() {
        if (waiters.get() == 0) {
            return;
        }
        permitLock.lock();
        try {
            permitAvailable.signal();
        } finally {
            permitLock.unlock();
        }
    }

    /** 在途已满：消息没有进入在途，只是被快速失败 */
    void onRejected() {
        rejected.increment();
    }

    /** 消费 lag 过高：主动丢弃准入，保护下游 */
    void onThrottled() {
        throttled.increment();
    }

    // ==================== 采样与快照 ====================

    synchronized void sample() {
        history.addLast(currentCumulative());
        while (history.size() > HISTORY_SIZE) {
            history.removeFirst();
        }
    }

    private Cumulative currentCumulative() {
        return new Cumulative(
                System.currentTimeMillis(),
                accepted.sum(), succeeded.sum(), failed.sum(), rejected.sum(),
                throttled.sum(), latency.copyCounts());
    }

    Map<String, Object> snapshot() {
        int permitCount = Math.max(1, permits);
        long flight = inFlight.get();
        long acceptedTotal = accepted.sum();
        long succeededTotal = succeeded.sum();
        long failedTotal = failed.sum();
        long rejectedTotal = rejected.sum();
        long throttledTotal = throttled.sum();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("label", channel.label());
        out.put("permits", permits);
        out.put("inFlight", flight);
        out.put("inFlightPercent", MqLatencyHistogram.round2(flight * 100.0 / permitCount));
        out.put("maxInFlight", maxInFlight.get());
        // 在途超过 80% 即视为接近饱和，是"该扩容或该降级"的早期信号
        out.put("saturated", flight * 100.0 / permitCount >= 80);
        out.put("accepted", acceptedTotal);
        out.put("succeeded", succeededTotal);
        out.put("failed", failedTotal);
        out.put("rejected", rejectedTotal);
        out.put("throttled", throttledTotal);
        out.put("waitCount", waitCount.sum());
        out.put("waitMillisTotal", waitNanos.sum() / 1_000_000L);
        out.put("failureRatePercent", ratePercent(failedTotal, acceptedTotal));
        out.put("rejectRatePercent",
                ratePercent(rejectedTotal + throttledTotal, acceptedTotal + rejectedTotal + throttledTotal));
        out.put("recent", recentSnapshot());
        return out;
    }

    /** 最近 60 秒窗口：速率与分位比累积值更能反映"当前是否健康" */
    private Map<String, Object> recentSnapshot() {
        Cumulative base;
        synchronized (this) {
            base = history.peekFirst();
        }
        Cumulative now = currentCumulative();

        long windowMillis = base == null
                ? Math.max(1, now.at() - createdAt)
                : Math.max(1, now.at() - base.at());
        double seconds = windowMillis / 1000.0;

        long dAccepted = base == null ? now.accepted() : now.accepted() - base.accepted();
        long dSucceeded = base == null ? now.succeeded() : now.succeeded() - base.succeeded();
        long dFailed = base == null ? now.failed() : now.failed() - base.failed();
        long dRejected = base == null ? now.rejected() : now.rejected() - base.rejected();
        long dThrottled = base == null ? now.throttled() : now.throttled() - base.throttled();

        long[] dBuckets = new long[now.buckets().length];
        for (int i = 0; i < dBuckets.length; i++) {
            long prev = base == null ? 0 : base.buckets()[i];
            dBuckets[i] = Math.max(0, now.buckets()[i] - prev);
        }

        Map<String, Object> recent = new LinkedHashMap<>();
        recent.put("windowSeconds", MqLatencyHistogram.round2(seconds));
        recent.put("acceptedPerSec", MqLatencyHistogram.round2(dAccepted / seconds));
        recent.put("succeededPerSec", MqLatencyHistogram.round2(dSucceeded / seconds));
        recent.put("failureRatePercent", ratePercent(dFailed, dAccepted));
        recent.put("rejectRatePercent", ratePercent(dRejected, dAccepted + dRejected));
        recent.put("throttleRatePercent", ratePercent(dThrottled, dAccepted + dThrottled));
        recent.put("p50Ms", MqLatencyHistogram.percentileMs(dBuckets, 0.50));
        recent.put("p95Ms", MqLatencyHistogram.percentileMs(dBuckets, 0.95));
        recent.put("p99Ms", MqLatencyHistogram.percentileMs(dBuckets, 0.99));
        return recent;
    }

    private static double ratePercent(long part, long total) {
        if (total <= 0) {
            return 0;
        }
        return MqLatencyHistogram.round2(part * 100.0 / total);
    }

    /** 累积值快照，用于计算窗口增量 */
    private record Cumulative(long at, long accepted, long succeeded, long failed, long rejected,
                              long throttled, long[] buckets) {
    }
}
