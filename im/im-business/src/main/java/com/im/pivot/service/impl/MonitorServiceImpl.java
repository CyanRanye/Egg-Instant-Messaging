package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.pivot.fanout.ChatBatcher;
import com.im.pivot.fanout.DanmakuBatcher;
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
public class MonitorServiceImpl implements MonitorService {
    private final ServerMonitor serverMonitor;
    private final SessionRegistry sessionRegistry;
    private final MqSendGate mqSendGate;
    private final WorldFanoutEngine fanoutEngine;
    private final DanmakuBatcher danmakuBatcher;
    private final ChatBatcher chatBatcher;
    private final PrivateAckMetrics privateAckMetrics;

    /** 服务器 CPU / 内存 / 磁盘 / JVM 堆监控。 */
    @Override
    public Map<String, Object> serverStats() {
        return serverMonitor.stats();
    }

    /** 各 WebSocket 通道连接数监控。 */
    @Override
    public Map<String, Object> wsStats() {
        return sessionRegistry.report();
    }

    /** 查询 MQ 发送反压监控数据。 */
    @Override
    public Map<String, Object> mqStats() {
        Map<String, Object> stats = mqSendGate.snapshot();
        // 落库回执投递漏斗：定向未命中 / 广播兜底命中 / 会话被摘除
        stats.put("privateAck", privateAckMetrics.snapshot());
        return stats;
    }

    /** 查询扇出引擎监控数据。两条通道的合批指标分别挂在 danmaku / chat 下 */
    @Override
    public Map<String, Object> fanoutStats() {
        Map<String, Object> stats = fanoutEngine.stats();
        stats.put("danmaku", danmakuBatcher.stats());
        stats.put("chat", chatBatcher.stats());
        return stats;
    }
}
