package com.im.pivot.mq;

/**
 * 极简令牌桶，用于消费 lag 背压时的准入限速。
 *
 * <p>为什么不用在途上限来限速：在途数量只反映"broker 确认时延"，broker 写得快时
 * 25k msg/s 也只有百余条在途，把许可从 10000 调到 2000 根本不会触发。
 * 真正要压的是"每秒放进来多少条"，所以这里单独按速率限流。</p>
 *
 * <p>临界区只有几次浮点运算，25k/s 的争用成本可以忽略。</p>
 */
final class SendTokenBucket {

    /** 允许的突发量：100ms 的额度，避免把均匀流量打成锯齿 */
    private static final double BURST_SECONDS = 0.1;

    private final long permitsPerSecond;
    private final double capacity;

    private double tokens;
    private long lastNanos;

    SendTokenBucket(long permitsPerSecond) {
        this.permitsPerSecond = permitsPerSecond;
        this.capacity = Math.max(1, permitsPerSecond * BURST_SECONDS);
        this.tokens = capacity;
    }

    /** @return true 表示放行；配置为非正数时视为不限速 */
    synchronized boolean tryAcquire() {
        if (permitsPerSecond <= 0) {
            return true;
        }
        long now = System.nanoTime();
        if (lastNanos == 0) {
            lastNanos = now;
        } else {
            long elapsed = now - lastNanos;
            if (elapsed > 0) {
                tokens = Math.min(capacity, tokens + elapsed * permitsPerSecond / 1_000_000_000.0);
                lastNanos = now;
            }
        }
        if (tokens >= 1.0) {
            tokens -= 1.0;
            return true;
        }
        return false;
    }

    long permitsPerSecond() {
        return permitsPerSecond;
    }
}
