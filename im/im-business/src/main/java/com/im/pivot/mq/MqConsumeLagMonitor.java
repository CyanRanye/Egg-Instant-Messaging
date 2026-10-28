package com.im.pivot.mq;

import com.im.pivot.config.NodeIdentity;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.remoting.RPCHook;
import org.apache.rocketmq.remoting.protocol.admin.ConsumeStats;
import org.apache.rocketmq.tools.admin.DefaultMQAdminExt;
import org.apache.rocketmq.tools.admin.MQAdminExt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 消费 lag 采集。
 *
 * <p>在途闸门管的是"未确认消息"，管不住"broker 已确认但消费者追不上"。当 broker 与 MySQL
 * 分离部署时，后者会表现为 broker 磁盘积压持续增长、消息延迟从秒级涨到分钟级。
 * 这里定期向 broker 查询各消费组的 lag，供 {@link MqSendGate} 做准入背压。</p>
 *
 * <p>采集失败一律视为"lag 未知"并放行（fail-open）：宁可退化成只有在途闸门，
 * 也不能因为监控组件出问题把整个聊天写链路卡死。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MqConsumeLagMonitor {

    private final MqBackpressureProperties properties;
    private final NodeIdentity nodeIdentity;

    @Value("${rocketmq.name-server:}")
    private String nameServer;

    private final Map<String, Long> lagByGroup = new ConcurrentHashMap<>();

    private volatile long lastSuccessAt = 0;
    private volatile DefaultMQAdminExt admin;
    private ScheduledExecutorService scheduler;

    @PostConstruct
    void init() {
        MqBackpressureProperties.Lag cfg = properties.getLag();
        if (!cfg.isEnabled()) {
            log.info("消费 lag 背压未启用（im.mq.backpressure.lag.enabled=false）");
            return;
        }
        long interval = Math.max(1000, cfg.getIntervalMillis());
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "mq-consume-lag-monitor");
            t.setDaemon(true);
            return t;
        });
        // 首次延迟一个周期，避开启动阶段的连接与预热
        scheduler.scheduleWithFixedDelay(this::poll, interval, interval, TimeUnit.MILLISECONDS);
        log.info("消费 lag 采集已启动: interval={}ms, soft={}, hard={}",
                interval, cfg.getSoftThreshold(), cfg.getHardThreshold());
    }

    @PreDestroy
    void destroy() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        shutdownAdmin();
    }

    /**
     * @return 该消费组当前积压条数；-1 表示未知（未启用/采集失败/数据过期）
     */
    public long lagOf(String consumerGroup) {
        if (!isAvailable()) {
            return -1;
        }
        Long lag = lagByGroup.get(consumerGroup);
        return lag == null ? -1 : lag;
    }

    /** 最近是否成功采到过数据 */
    public boolean isAvailable() {
        long cfg = Math.max(1000, properties.getLag().getIntervalMillis());
        long last = lastSuccessAt;
        return properties.getLag().isEnabled() && last > 0
                && System.currentTimeMillis() - last <= cfg * 3;
    }

    // ==================== 采集 ====================

    private void poll() {
        try {
            MQAdminExt current = ensureAdmin();
            boolean anySuccess = false;
            for (MqChannel channel : MqChannel.values()) {
                String group = channel.consumerGroup();
                try {
                    ConsumeStats stats = current.examineConsumeStats(group);
                    long diff = stats == null ? 0 : stats.computeTotalDiff();
                    lagByGroup.put(group, Math.max(0, diff));
                    anySuccess = true;
                } catch (Exception e) {
                    // 单个组查不到（未上线/无消费位点）不影响其它组
                    lagByGroup.remove(group);
                    log.debug("查询消费 lag 失败: group={}, error={}", group, e.getMessage());
                }
            }
            if (anySuccess) {
                lastSuccessAt = System.currentTimeMillis();
            }
        } catch (Exception e) {
            log.warn("消费 lag 采集失败，下个周期重建 admin 客户端: {}", e.getMessage());
            shutdownAdmin();
        }
    }

    private MQAdminExt ensureAdmin() throws Exception {
        DefaultMQAdminExt current = admin;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (admin != null) {
                return admin;
            }
            DefaultMQAdminExt next = new DefaultMQAdminExt((RPCHook) null);
            next.setNamesrvAddr(nameServer);
            next.setAdminExtGroup("im-lag-monitor");
            next.setInstanceName("im-lag-" + nodeIdentity.getNodeId() + "-" + System.currentTimeMillis());
            next.start();
            admin = next;
            log.info("消费 lag 采集客户端已连接: namesrv={}", nameServer);
            return next;
        }
    }

    private synchronized void shutdownAdmin() {
        DefaultMQAdminExt current = admin;
        admin = null;
        if (current != null) {
            try {
                current.shutdown();
            } catch (Exception ignored) {
                // 关闭失败无需处理，下次会重新创建
            }
        }
    }
}
