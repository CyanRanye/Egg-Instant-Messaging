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
 * </pre>
 *
 * <p>permits 是"在途消息"上限，不是队列长度：许可只在 broker 确认（或失败）后归还，
 * 因此它同时约束了堆内存与 broker 侧积压。</p>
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

    /** 单通道配额 */
    public static class Channel {

        /** 在途消息上限；<=0 视为关闭该通道的限流（不建议） */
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
}
