package com.im.pivot.service;

import java.util.Map;

/**
 * 服务监控数据聚合服务：CPU / WS 连接 / MQ 反压 / 扇出引擎指标。
 */
public interface MonitorService {
    /** 服务器 CPU / 内存 / 磁盘 / JVM 堆监控 */
    Map<String, Object> serverStats();

    /** 各 WebSocket 通道连接数监控 */
    Map<String, Object> wsStats();

    /**
     * MQ 发送反压监控：每个通道的许可数、在途量、成功率、拒绝率与发送时延分位。
     * 压测时优先看 private-persist 的 rejectRatePercent 与 p99Ms。
     */
    Map<String, Object> mqStats();

    /**
     * 扇出引擎监控：连接数、已投递帧数、各频道订阅数，以及两级丢弃计数。
     */
    Map<String, Object> fanoutStats();
}
