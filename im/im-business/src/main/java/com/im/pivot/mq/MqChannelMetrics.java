package com.im.pivot.mq;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * 单通道发送指标：在途量、成功/失败/拒绝计数、发送时延分位。
 *
 * <p>只做内存计数，不依赖 Micrometer/Actuator；由 {@link MqSendGate} 每 10 秒
 * 采样一次，controller 读取时用"当前累积值 - 60 秒前采样值"算出窗口速率。</p>
 */
public class MqChannelMetrics {

    /** 环形采样深度：6 × 10s = 60s 窗口 */
    private static final int HISTORY_SIZE = 6;

    private final MqChannel channel;
    private final AtomicLong inFlight = new AtomicLong();
    private final AtomicLong maxInFlight = new AtomicLong();
    private final LongAdder accepted = new LongAdder();
    private final LongAdder succeeded = new LongAdder();
    private final LongAdder failed = new LongAdder();
    private final LongAdder rejected = new LongAdder();
    private final MqLatencyHistogram latency = new MqLatencyHistogram();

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

    /** 拿到许可，消息进入在途 */
    void onAccepted() {
        accepted.increment();
        long current = inFlight.incrementAndGet();
        maxInFlight.accumulateAndGet(current, Math::max);
    }

    void onSucceeded(long latencyMicros) {
        latency.record(latencyMicros);
        succeeded.increment();
        inFlight.decrementAndGet();
    }

    void onFailed(long latencyMicros) {
        latency.record(latencyMicros);
        failed.increment();
        inFlight.decrementAndGet();
    }

    /** 网关拒绝：消息没有进入在途，只是被快速失败 */
    void onRejected() {
        rejected.increment();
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
                latency.copyCounts());
    }

    Map<String, Object> snapshot() {
        int permitCount = Math.max(1, permits);
        long flight = inFlight.get();
        long acceptedTotal = accepted.sum();
        long succeededTotal = succeeded.sum();
        long failedTotal = failed.sum();
        long rejectedTotal = rejected.sum();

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
        out.put("failureRatePercent", ratePercent(failedTotal, acceptedTotal));
        out.put("rejectRatePercent", ratePercent(rejectedTotal, acceptedTotal + rejectedTotal));
        out.put("recent", recentSnapshot());
        return out;
    }

    /** 最近 60 秒窗口：速率与分位比累积值更能反映"现在是否健康" */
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
    private record Cumulative(long at, long accepted, long succeeded, long failed, long rejected, long[] buckets) {
    }
}
