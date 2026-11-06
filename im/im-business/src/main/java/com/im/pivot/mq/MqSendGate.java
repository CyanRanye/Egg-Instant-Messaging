package com.im.pivot.mq;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendCallback;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.stereotype.Component;

import java.util.Date;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * MQ 异步发送的有界闸门 + 消费 lag 背压。
 *
 * <p>原实现直接 {@code rocketMQTemplate.asyncSend}，在途消息数没有任何上限：
 * broker 变慢时消息全堆在客户端的异步发送队列里，既撑爆堆（3.9GB/4GB），
 * 又让 ACK 率一路掉到 51%，而调用方毫不知情。</p>
 *
 * <p>三层保护，语义从内到外：</p>
 * <ol>
 *   <li><b>在途上限</b>：许可只在 broker 确认（成功/失败）后归还，所以"许可数"就是硬性的
 *       在途上限，直接约束堆内存与客户端队列；</li>
 *   <li><b>lag 背压</b>：下游落库追不上时，按消费 lag 分档限流——SOFT 用令牌桶把准入速率
 *       压到配置值，HARD 直接全量拒收，直到回落到 SOFT 阈值以下（带回滞）；</li>
 *   <li><b>快速失败 + 消费侧有界等待</b>：生产侧（WebSocket 线程）{@code max-wait-millis=0}，
 *       拿不到许可立刻抛 {@link MqBusyException} 回客户端"服务繁忙"，绝不排队；
 *       消费侧（落库/扇出消费线程）允许有限等待（默认 groupFanout 500ms），
 *       由许可归还<b>精确唤醒</b>而不是固定粒度轮询，超时同样抛错——任何情况下都不做无界排队。</li>
 * </ol>
 *
 * <p>通道之间独立配额与独立 lag，群扇出的突发不会把私聊落库饿死。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MqSendGate {

    /** 准入档位 */
    public enum LagMode {
        /** 正常放行 */
        NORMAL,
        /** 积压偏高：按令牌桶限速准入 */
        SOFT,
        /** 积压严重：全量拒收 */
        HARD
    }

    private final RocketMQTemplate rocketMQTemplate;
    private final MqBackpressureProperties properties;
    private final MqConsumeLagMonitor lagMonitor;

    private final Map<MqChannel, MqChannelMetrics> metrics = new EnumMap<>(MqChannel.class);
    private final Map<MqChannel, SendTokenBucket> buckets = new EnumMap<>(MqChannel.class);
    private final Map<MqChannel, AtomicReference<LagMode>> modes = new EnumMap<>(MqChannel.class);
    /** 饱和告警节流：每个通道 30s 内最多一条 */
    private final Map<MqChannel, AtomicLong> lastSaturationWarnAt = new EnumMap<>(MqChannel.class);

    private ScheduledExecutorService sampler;

    @PostConstruct
    void init() {
        MqBackpressureProperties.Lag lagCfg = properties.getLag();
        for (MqChannel channel : MqChannel.values()) {
            MqBackpressureProperties.Channel cfg = properties.channel(channel);
            int permits = cfg.getPermits() > 0 ? cfg.getPermits() : channel.defaultPermits();
            cfg.setPermits(permits);
            metrics.put(channel, new MqChannelMetrics(channel, permits));
            buckets.put(channel, new SendTokenBucket(lagCfg.getSoftAdmitPerSecond()));
            modes.put(channel, new AtomicReference<>(LagMode.NORMAL));
            lastSaturationWarnAt.put(channel, new AtomicLong(0));
        }
        sampler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "mq-send-gate-sampler");
            t.setDaemon(true);
            return t;
        });
        sampler.scheduleWithFixedDelay(this::sampleAndAdjust, 10, 10, TimeUnit.SECONDS);

        log.info("MQ 发送反压已装配: enabled={}, lagBackpressure={}, private-persist={}, group-persist={}, group-fanout={}",
                properties.isEnabled(), lagCfg.isEnabled(),
                capabilities(MqChannel.PRIVATE_PERSIST),
                capabilities(MqChannel.GROUP_PERSIST),
                capabilities(MqChannel.GROUP_FANOUT));
    }

    @PreDestroy
    void destroy() {
        if (sampler != null) {
            sampler.shutdownNow();
            sampler = null;
        }
    }

    /**
     * 有界异步发送。
     *
     * @throws MqBusyException 在途已满或正在 lag 背压，消息未进入 MQ，调用方应回"服务繁忙"
     */
    public void sendAsync(MqChannel channel, String destination, Object payload, SendCallback callback) {
        MqChannelMetrics channelMetrics = metrics.get(channel);
        MqBackpressureProperties.Channel cfg = properties.channel(channel);

        if (properties.isEnabled()) {
            MqBusyException.Reason rejectedReason = admit(channel, channelMetrics, cfg);
            if (rejectedReason != null) {
                if (rejectedReason == MqBusyException.Reason.CONSUME_LAG) {
                    channelMetrics.onThrottled();
                } else {
                    channelMetrics.onRejected();
                }
                throw new MqBusyException(channel, channelMetrics.inFlight(), cfg.getPermits(), rejectedReason);
            }
        } else {
            // 降级直通：不拒绝，但仍计数以便观察真实在途
            channelMetrics.tryEnter(Integer.MAX_VALUE);
        }

        SendTicket ticket = new SendTicket(channelMetrics);
        try {
            rocketMQTemplate.asyncSend(destination, payload, new GuardedCallback(ticket, callback));
        } catch (RuntimeException | Error e) {
            // 同步抛出：消息根本没进客户端队列，必须立刻归还名额，否则会永久泄漏
            ticket.failed();
            throw e;
        }
    }

    /**
     * 准入判定。
     *
     * @return null 表示放行；否则返回拒绝原因
     */
    private MqBusyException.Reason admit(MqChannel channel, MqChannelMetrics channelMetrics,
                                         MqBackpressureProperties.Channel cfg) {
        LagMode mode = modeOf(channel);
        if (mode == LagMode.HARD) {
            return MqBusyException.Reason.CONSUME_LAG;
        }
        if (mode == LagMode.SOFT) {
            SendTokenBucket bucket = buckets.get(channel);
            if (bucket != null && !bucket.tryAcquire()) {
                return MqBusyException.Reason.CONSUME_LAG;
            }
        }
        return tryEnter(channelMetrics, cfg.getPermits(), cfg.getMaxWaitMillis())
                ? null
                : MqBusyException.Reason.IN_FLIGHT;
    }

    /**
     * 有界等待准入。
     *
     * <p>名额归还时由 {@link MqChannelMetrics#awaitPermit(int, long)} 精确唤醒，
     * 不再按固定 1ms 粒度 {@code parkNanos} 空转：32 个消费线程同时等待时，
     * 每秒 32000 次无效唤醒会白烧 CPU，而且延迟仍被拖到最长 maxWait。</p>
     *
     * <p>被中断时立即结束等待（返回 false），由调用方抛错，不吞掉中断标记。</p>
     */
    private boolean tryEnter(MqChannelMetrics channelMetrics, int limit, long maxWaitMillis) {
        if (channelMetrics.tryEnter(limit)) {
            return true;
        }
        if (maxWaitMillis <= 0) {
            return false;
        }
        long deadline = System.nanoTime() + maxWaitMillis * 1_000_000L;
        boolean interrupted = false;
        try {
            while (true) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    return false;
                }
                if (channelMetrics.tryEnter(limit)) {
                    return true;
                }
                if (channelMetrics.awaitPermit(limit, remaining)) {
                    interrupted = true;
                    return false;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // ==================== 指标读取 ====================

    public boolean isEnabled() {
        return properties.isEnabled();
    }

    public long inFlight(MqChannel channel) {
        MqChannelMetrics m = metrics.get(channel);
        return m == null ? 0 : m.inFlight();
    }

    public int permits(MqChannel channel) {
        return properties.channel(channel).getPermits();
    }

    public LagMode modeOf(MqChannel channel) {
        AtomicReference<LagMode> ref = modes.get(channel);
        return ref == null ? LagMode.NORMAL : ref.get();
    }

    /** 供 /api/admin/monitor/mq 输出 */
    public Map<String, Object> snapshot() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", properties.isEnabled());
        out.put("lagMonitoring", lagMonitor.isAvailable());
        out.put("timestamp", new Date());
        Map<String, Object> channels = new LinkedHashMap<>();
        for (MqChannel channel : MqChannel.values()) {
            MqChannelMetrics m = metrics.get(channel);
            if (m == null) {
                continue;
            }
            Map<String, Object> item = m.snapshot();
            item.put("consumerGroup", channel.consumerGroup());
            item.put("consumeLag", lagMonitor.lagOf(channel.consumerGroup()));
            item.put("lagMode", modeOf(channel).name());
            item.put("lagSource", channel.lagSource());
            item.put("admitPerSecond", properties.getLag().getSoftAdmitPerSecond());
            channels.put(channel.key(), item);
        }
        out.put("channels", channels);
        return out;
    }

    // ==================== 采样 / lag 档位调整 ====================

    /**
     * 采样并调整准入档位。
     *
     * <p>包可见是为了让单测能直接驱动一次采样，不必等到 10 秒的调度周期。</p>
     */
    void sampleAndAdjust() {
        long now = System.currentTimeMillis();
        boolean lagEnabled = properties.getLag().isEnabled() && properties.isEnabled();
        MqBackpressureProperties.Lag lagCfg = properties.getLag();

        for (MqChannel channel : MqChannel.values()) {
            MqChannelMetrics m = metrics.get(channel);
            if (m == null) {
                continue;
            }
            m.sample();

            // 三个通道一视同仁地按 lag 分档；区别只在数据来源——
            // BROADCASTING 通道的 lag 由消费者按本地位点算出并登记（见 MqLocalLagRegistry），
            // 取不到时 lagOf 返回 -1，decideMode 按放行处理。
            if (lagEnabled) {
                applyMode(channel, decideMode(lagMonitor.lagOf(channel.consumerGroup()), lagCfg, modeOf(channel)));
            } else if (modeOf(channel) != LagMode.NORMAL) {
                applyMode(channel, LagMode.NORMAL);
            }

            int permits = m.permits();
            if (!properties.isEnabled() || permits <= 0) {
                continue;
            }
            boolean nearCapacity = m.inFlight() * 100.0 / permits >= 80;
            AtomicLong lastWarn = lastSaturationWarnAt.get(channel);
            if (nearCapacity && lastWarn != null && now - lastWarn.get() >= 30_000) {
                lastWarn.set(now);
                log.warn("MQ 通道接近饱和: channel={}, inFlight={}/{}, lagMode={}",
                        channel.key(), m.inFlight(), permits, modeOf(channel));
            }
        }
    }

    /**
     * 档位判定，带迟滞：进入 HARD 后必须回落到 SOFT 阈值以下才解除，
     * 避免 lag 在阈值附近抖动导致准入忽开忽关。
     */
    private LagMode decideMode(long lag, MqBackpressureProperties.Lag cfg, LagMode current) {
        if (lag < 0) {
            return LagMode.NORMAL;
        }
        if (lag >= cfg.getHardThreshold()) {
            return LagMode.HARD;
        }
        if (current == LagMode.HARD && lag > cfg.getSoftThreshold()) {
            return LagMode.HARD;
        }
        if (lag >= cfg.getSoftThreshold()) {
            return LagMode.SOFT;
        }
        return LagMode.NORMAL;
    }

    private void applyMode(MqChannel channel, LagMode next) {
        AtomicReference<LagMode> ref = modes.get(channel);
        if (ref == null) {
            return;
        }
        LagMode prev = ref.getAndSet(next);
        if (prev != next) {
            log.warn("MQ 准入档位切换: channel={}, {} -> {}, lag={}, admitPerSecond={}",
                    channel.key(), prev, next,
                    lagMonitor.lagOf(channel.consumerGroup()),
                    next == LagMode.SOFT ? properties.getLag().getSoftAdmitPerSecond() : -1);
        }
    }

    private String capabilities(MqChannel channel) {
        MqBackpressureProperties.Channel cfg = properties.channel(channel);
        return cfg.getPermits() + "(maxWait=" + cfg.getMaxWaitMillis() + "ms)";
    }

    // ==================== 单次发送的生命周期 ====================

    /**
     * 一次发送的凭据：保证在途名额只归还一次、指标只记一次。
     */
    private static final class SendTicket {

        private final MqChannelMetrics metrics;
        private final long startNanos = System.nanoTime();
        private final AtomicBoolean finished = new AtomicBoolean(false);

        SendTicket(MqChannelMetrics metrics) {
            this.metrics = metrics;
        }

        void succeeded() {
            if (finish()) {
                metrics.onSucceeded(elapsedMicros());
            }
        }

        void failed() {
            if (finish()) {
                metrics.onFailed(elapsedMicros());
            }
        }

        private boolean finish() {
            return finished.compareAndSet(false, true);
        }

        private long elapsedMicros() {
            return (System.nanoTime() - startNanos) / 1_000L;
        }
    }

    /**
     * 包装调用方回调：先记指标、归还在途名额，再执行原回调。
     * 原回调自身抛异常不能影响名额归还，否则一次业务 bug 就会把通道锁死。
     */
    private final class GuardedCallback implements SendCallback {

        private final SendTicket ticket;
        private final SendCallback delegate;

        GuardedCallback(SendTicket ticket, SendCallback delegate) {
            this.ticket = ticket;
            this.delegate = delegate;
        }

        @Override
        public void onSuccess(SendResult sendResult) {
            ticket.succeeded();
            if (delegate != null) {
                try {
                    delegate.onSuccess(sendResult);
                } catch (Throwable t) {
                    log.warn("MQ 发送成功回调执行失败: {}", t.toString());
                }
            }
        }

        @Override
        public void onException(Throwable e) {
            ticket.failed();
            if (delegate != null) {
                try {
                    delegate.onException(e);
                } catch (Throwable t) {
                    log.warn("MQ 发送失败回调执行失败: {}", t.toString());
                }
            }
        }
    }
}
