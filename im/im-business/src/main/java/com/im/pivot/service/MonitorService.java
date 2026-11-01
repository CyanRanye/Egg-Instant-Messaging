package com.im.pivot.service;

import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.monitor.ServerMonitor;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.mq.MqSendGate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 服务监控数据聚合服务：CPU / WS 连接 / MQ 反压 / 扇出引擎指标。
 */
@Service
@RequiredArgsConstructor
public class MonitorService {
    private final ServerMonitor serverMonitor;
    private final SessionRegistry sessionRegistry;
    private final MqSendGate mqSendGate;
    private final WorldFanoutEngine fanoutEngine;

    /** 服务器 CPU / 内存 / 磁盘 / JVM 堆监控 */
    public Map<String, Object> serverStats() {
        return serverMonitor.stats();
    }

    /** 各 WebSocket 通道连接数监控 */
    public Map<String, Object> wsStats() {
        return sessionRegistry.report();
    }

    /**
     * MQ 发送反压监控：每个通道的许可数、在途量、成功率、拒绝率与发送时延分位。
     * 压测时优先看 private-persist 的 rejectRatePercent 与 p99Ms。
     */
    public Map<String, Object> mqStats() {
        return mqSendGate.snapshot();
    }

    /**
     * 扇出引擎监控：连接数、已投递帧数、各频道订阅数，以及两级丢弃计数。
     */
    public Map<String, Object> fanoutStats() {
        return fanoutEngine.stats();
    }
}
