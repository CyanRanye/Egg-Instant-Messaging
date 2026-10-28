package com.im.pivot.mq;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * MQ 反压配置。
 *
 * <pre>
 * im:
 *   mq:
 *     backpressure:
 *       enabled: true
 *       private-persist: { permits: 10000, max-wait-millis: 0 }
 *       group-persist:   { permits: 4000,  max-wait-millis: 0 }
 *       group-fanout:    { permits: 6000,  max-wait-millis: 500 }
 *       lag:
 *         enabled: true
 *         soft-threshold: 50000
 *         hard-threshold: 200000
 *         soft-admit-per-second: 8000
 * </pre>
 *
 * <p>permits 是"在途消息"上限，不是队列长度：许可只在 broker 确认（或失败）后归还，
 * 因此它同时约束了堆内存与客户端发送队列。</p>
 */
@Component
@ConfigurationProperties(prefix = "im.mq.backpressure")
public class MqBackpressureProperties {

    /** 关闭后所有通道直通（保留指标采集），用于线上快速降级。 */
    private boolean enabled = true;

    private Channel privatePersist = new Channel(MqChannel.PRIVATE_PERSIST.defaultPermits(), 0);

    private Channel groupPersist = new Channel(MqChannel.GROUP_PERSIST.defaultPermits(), 0);

    /** 消费链路可以短暂等待，避免被 MQ 重投放大成风暴。 */
    private Channel groupFanout = new Channel(MqChannel.GROUP_FANOUT.defaultPermits(), 500);

    private Lag lag = new Lag();

    public Channel channel(MqChannel channel) {
        return switch (channel) {
            case PRIVATE_PERSIST -> privatePersist;
            case GROUP_PERSIST -> groupPersist;
            case GROUP_FANOUT -> groupFanout;
        };
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Channel getPrivatePersist() {
        return privatePersist;
    }

    public void setPrivatePersist(Channel privatePersist) {
        this.privatePersist = privatePersist;
    }

    public Channel getGroupPersist() {
        return groupPersist;
    }

    public void setGroupPersist(Channel groupPersist) {
        this.groupPersist = groupPersist;
    }

    public Channel getGroupFanout() {
        return groupFanout;
    }

    public void setGroupFanout(Channel groupFanout) {
        this.groupFanout = groupFanout;
    }

    public Lag getLag() {
        return lag;
    }

    public void setLag(Lag lag) {
        this.lag = lag;
    }

    /** 单通道配额 */
    public static class Channel {

        /** 在途消息上限；<=0 视为使用通道默认值 */
        private int permits;

        /**
         * 拿不到许可时最多等待多久再拒绝。
         * WS 线程必须为 0（立即拒绝，不能阻塞 Tomcat 工作线程）；
         * 消费线程可以给几百毫秒，把"瞬时打满"消化掉而不是立刻触发 MQ 重投。
         */
        private long maxWaitMillis;

        public Channel() {
        }

        public Channel(int permits, long maxWaitMillis) {
            this.permits = permits;
            this.maxWaitMillis = maxWaitMillis;
        }

        public int getPermits() {
            return permits;
        }

        public void setPermits(int permits) {
            this.permits = permits;
        }

        public long getMaxWaitMillis() {
            return maxWaitMillis;
        }

        public void setMaxWaitMillis(long maxWaitMillis) {
            this.maxWaitMillis = maxWaitMillis;
        }
    }

    /**
     * 消费 lag 背压。
     *
     * <p>在途闸门只管"没被 broker 确认的消息"，管不住"broker 已确认但消费者追不上"的积压。
     * 当 broker 独立部署、写入远快于 MySQL 落库时，积压会停在 broker 磁盘上，
     * 消息延迟从秒级涨到分钟级，而发送方毫不知情。这一组参数用来把 lag 变成准入信号。</p>
     */
    public static class Lag {

        private boolean enabled = true;

        /** 采集间隔，同时也是 lag 变化的最短感知周期 */
        private long intervalMillis = 10_000;

        /** 超过该积压量进入 SOFT：限速准入 */
        private long softThreshold = 50_000;

        /** 超过该积压量进入 HARD：全量拒收，直到回落到 softThreshold 以下（带回滞） */
        private long hardThreshold = 200_000;

        /** SOFT 档每通道每秒准入上限；<=0 表示 SOFT 档只做在途限制、不额外限速 */
        private long softAdmitPerSecond = 8_000;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public long getIntervalMillis() {
            return intervalMillis;
        }

        public void setIntervalMillis(long intervalMillis) {
            this.intervalMillis = intervalMillis;
        }

        public long getSoftThreshold() {
            return softThreshold;
        }

        public void setSoftThreshold(long softThreshold) {
            this.softThreshold = softThreshold;
        }

        public long getHardThreshold() {
            return hardThreshold;
        }

        public void setHardThreshold(long hardThreshold) {
            this.hardThreshold = hardThreshold;
        }

        public long getSoftAdmitPerSecond() {
            return softAdmitPerSecond;
        }

        public void setSoftAdmitPerSecond(long softAdmitPerSecond) {
            this.softAdmitPerSecond = softAdmitPerSecond;
        }
    }
}
