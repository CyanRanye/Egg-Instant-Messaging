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
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * MQ 异步发送的有界闸门。
 *
 * <p>原实现直接 {@code rocketMQTemplate.asyncSend}，在途消息数没有任何上限：
 * broker 变慢时消息全堆在客户端的异步发送队列里，既撑爆堆（3.9GB/4GB），
 * 又让 ACK 率一路掉到 51%，而调用方毫不知情。</p>
 *
 * <p>现在的语义：</p>
 * <ol>
 *   <li>发送前抢占所属通道的许可，拿不到就立刻抛 {@link MqBusyException}，绝不排队；</li>
 *   <li>许可在 broker 确认（成功/失败）后归还，所以"许可数"就是硬性的在途上限；</li>
 *   <li>每次发送记录时延、成功/失败/拒绝，供 /api/monitor/mq 读取。</li>
 * </ol>
 *
 * <p>通道之间独立配额，群扇出的突发不会把私聊落库饿死。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MqSendGate {

    private final RocketMQTemplate rocketMQTemplate;
    private final MqBackpressureProperties properties;

    private final Map<MqChannel, Semaphore> semaphores = new EnumMap<>(MqChannel.class);
    private final Map<MqChannel, MqChannelMetrics> metrics = new EnumMap<>(MqChannel.class);
    /** 饱和告警节流：每个通道 30s 内最多一条 */
    private final Map<MqChannel, AtomicLong> lastSaturationWarnAt = new EnumMap<>(MqChannel.class);

    private ScheduledExecutorService sampler;

    @PostConstruct
    void init() {
        for (MqChannel channel : MqChannel.values()) {
            MqBackpressureProperties.Channel cfg = properties.channel(channel);
            int permits = cfg.getPermits() > 0 ? cfg.getPermits() : channel.defaultPermits();
            cfg.setPermits(permits);
            // 非公平信号量：过载时优先保证吞吐，不保证先来先服务
            semaphores.put(channel, new Semaphore(permits, false));
            metrics.put(channel, new MqChannelMetrics(channel, permits));
            lastSaturationWarnAt.put(channel, new AtomicLong(0));
        }
        sampler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "mq-send-gate-sampler");
            t.setDaemon(true);
            return t;
        });
        sampler.scheduleWithFixedDelay(this::sampleAndWarn, 10, 10, TimeUnit.SECONDS);

        log.info("MQ 发送反压已装配: enabled={}, private-persist={}, group-persist={}, group-fanout={}",
                properties.isEnabled(),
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
     * @throws MqBusyException 通道在途已满，消息未进入 MQ，调用方应回"服务繁忙"
     */
    public void sendAsync(MqChannel channel, String destination, Object payload, SendCallback callback) {
        MqChannelMetrics channelMetrics = metrics.get(channel);
        MqBackpressureProperties.Channel cfg = properties.channel(channel);

        boolean permitHeld = false;
        if (properties.isEnabled()) {
            permitHeld = tryAcquire(semaphores.get(channel), cfg.getMaxWaitMillis());
            if (!permitHeld) {
                channelMetrics.onRejected();
                throw new MqBusyException(channel, channelMetrics.inFlight(), cfg.getPermits());
            }
        }

        SendTicket ticket = new SendTicket(channelMetrics, semaphores.get(channel), permitHeld);
        channelMetrics.onAccepted();
        try {
            rocketMQTemplate.asyncSend(destination, payload, new GuardedCallback(ticket, callback));
        } catch (RuntimeException | Error e) {
            // 同步抛出：消息根本没进客户端队列，必须立刻归还许可，否则会永久泄漏
            ticket.failed();
            throw e;
        }
    }

    private boolean tryAcquire(Semaphore semaphore, long maxWaitMillis) {
        if (semaphore == null) {
            return false;
        }
        try {
            return maxWaitMillis > 0
                    ? semaphore.tryAcquire(maxWaitMillis, TimeUnit.MILLISECONDS)
                    : semaphore.tryAcquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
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

    /** 供 /api/monitor/mq 输出 */
    public Map<String, Object> snapshot() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", properties.isEnabled());
        out.put("timestamp", new Date());
        Map<String, Object> channels = new LinkedHashMap<>();
        for (MqChannel channel : MqChannel.values()) {
            MqChannelMetrics m = metrics.get(channel);
            if (m != null) {
                channels.put(channel.key(), m.snapshot());
            }
        }
        out.put("channels", channels);
        return out;
    }

    private void sampleAndWarn() {
        long now = System.currentTimeMillis();
        for (MqChannel channel : MqChannel.values()) {
            MqChannelMetrics m = metrics.get(channel);
            if (m == null) {
                continue;
            }
            m.sample();
            int permits = m.permits();
            if (!properties.isEnabled() || permits <= 0) {
                continue;
            }
            boolean nearCapacity = m.inFlight() * 100.0 / permits >= 80;
            AtomicLong lastWarn = lastSaturationWarnAt.get(channel);
            if (nearCapacity && lastWarn != null && now - lastWarn.get() >= 30_000) {
                lastWarn.set(now);
                log.warn("MQ 通道接近饱和: channel={}, inFlight={}/{}, 建议核对消费者积压与发送超时配置",
                        channel.key(), m.inFlight(), permits);
            }
        }
    }

    private String capabilities(MqChannel channel) {
        MqBackpressureProperties.Channel cfg = properties.channel(channel);
        return cfg.getPermits() + "(maxWait=" + cfg.getMaxWaitMillis() + "ms)";
    }

    // ==================== 单次发送的生命周期 ====================

    /**
     * 一次发送的凭据：保证许可只归还一次、指标只记一次。
     */
    private static final class SendTicket {

        private final MqChannelMetrics metrics;
        private final Semaphore semaphore;
        private final boolean permitHeld;
        private final long startNanos = System.nanoTime();
        private final AtomicBoolean finished = new AtomicBoolean(false);

        SendTicket(MqChannelMetrics metrics, Semaphore semaphore, boolean permitHeld) {
            this.metrics = metrics;
            this.semaphore = semaphore;
            this.permitHeld = permitHeld;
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
            if (!finished.compareAndSet(false, true)) {
                return false;
            }
            if (permitHeld && semaphore != null) {
                semaphore.release();
            }
            return true;
        }

        private long elapsedMicros() {
            return (System.nanoTime() - startNanos) / 1_000L;
        }
    }

    /**
     * 包装调用方回调：先归还许可、记指标，再执行原回调。
     * 原回调自身抛异常不能影响许可归还，否则一次业务 bug 就会把通道锁死。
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
