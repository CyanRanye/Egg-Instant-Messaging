package com.im.pivot.mq;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * 轻量发送时延直方图（微秒）。
 *
 * <p>用固定分桶代替 HdrHistogram：无额外依赖、无每样本对象分配，
 * 20k msg/s 下开销可忽略，p50/p95/p99 精度足够用于容量判断。</p>
 */
final class MqLatencyHistogram {

    /** 分桶上界（微秒），最后一桶为溢出桶 */
    private static final long[] EDGE_US = {
            200, 500, 1_000, 2_000, 5_000, 10_000, 20_000,
            50_000, 100_000, 200_000, 500_000, 1_000_000, 3_000_000, 10_000_000
    };

    private final LongAdder[] buckets = new LongAdder[EDGE_US.length + 1];
    private final AtomicLong total = new AtomicLong();

    MqLatencyHistogram() {
        for (int i = 0; i < buckets.length; i++) {
            buckets[i] = new LongAdder();
        }
    }

    void record(long latencyMicros) {
        long v = Math.max(0, latencyMicros);
        buckets[indexOf(v)].increment();
        total.incrementAndGet();
    }

    long total() {
        return total.get();
    }

    long[] copyCounts() {
        long[] copy = new long[buckets.length];
        for (int i = 0; i < buckets.length; i++) {
            copy[i] = buckets[i].sum();
        }
        return copy;
    }

    private static int indexOf(long micros) {
        for (int i = 0; i < EDGE_US.length; i++) {
            if (micros <= EDGE_US[i]) {
                return i;
            }
        }
        return EDGE_US.length;
    }

    /**
     * 由累积计数计算分位值，返回毫秒。
     *
     * @param counts       分桶计数
     * @param percentile   0~1，例如 0.99
     */
    static double percentileMs(long[] counts, double percentile) {
        long sum = 0;
        for (long c : counts) {
            sum += c;
        }
        if (sum <= 0) {
            return 0;
        }
        long target = (long) Math.ceil(sum * percentile);
        long acc = 0;
        for (int i = 0; i < counts.length; i++) {
            acc += counts[i];
            if (acc >= target) {
                long upperUs = i < EDGE_US.length ? EDGE_US[i] : EDGE_US[EDGE_US.length - 1];
                return round2(upperUs / 1000.0);
            }
        }
        return round2(EDGE_US[EDGE_US.length - 1] / 1000.0);
    }

    static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
