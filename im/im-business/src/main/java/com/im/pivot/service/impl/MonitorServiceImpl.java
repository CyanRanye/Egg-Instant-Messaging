package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.pivot.fanout.ChatBatcher;
import com.im.pivot.fanout.DanmakuBatcher;
import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.monitor.ServerMonitor;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.mq.MqSendGate;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 服务监控数据聚合服务：CPU / WS 连接 / MQ 反压 / 扇出引擎指标。
 */
@Service
@RequiredArgsConstructor
public class MonitorServiceImpl implements MonitorService {
    private final ServerMonitor serverMonitor;
    private final SessionRegistry sessionRegistry;
    private final MqSendGate mqSendGate;
    @Qualifier("worldFanoutEngine")
    private final WorldFanoutEngine worldFanoutEngine;
    @Qualifier("liveFanoutEngine")
    private final WorldFanoutEngine liveFanoutEngine;
    @Qualifier("privateFanoutEngine")
    private final WorldFanoutEngine privateFanoutEngine;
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
        Map<String, Object> core = worldFanoutEngine.stats();
        Map<String, Object> live = liveFanoutEngine.stats();
        Map<String, Object> priv = privateFanoutEngine.stats();

        Map<String, Object> stats = new LinkedHashMap<>();
        // 顶层字段保持旧契约（监控页直接读取），值为三个引擎的汇总
        stats.put("sinks", sumInt(core, live, priv, "sinks"));
        stats.put("deliveredFrames", sumLong(core, live, priv, "deliveredFrames"));
        stats.put("readyQueueDepth", sumInt(core, live, priv, "readyQueueDepth"));
        // 顶层水位按三个引擎的每连接队列容量之和计算，避免只取直播队列当分母导致监控页误报
        stats.put("liveQueueCapacity", sumInt(core, live, priv, "liveQueueCapacity"));
        stats.put("shardTasksDropped", sumLong(core, live, priv, "shardTasksDropped"));
        stats.put("sinkFramesDropped", sumLong(core, live, priv, "sinkFramesDropped"));
        stats.put("frameBatchEnabled", core.get("frameBatchEnabled"));
        stats.put("batchedFrames", sumLong(core, live, priv, "batchedFrames"));
        stats.put("batchedMessages", sumLong(core, live, priv, "batchedMessages"));
        stats.put("entryBatchedFrames", sumLong(core, live, priv, "entryBatchedFrames"));
        stats.put("drainBatchedFrames", sumLong(core, live, priv, "drainBatchedFrames"));
        stats.put("batchFallbacks", sumLong(core, live, priv, "batchFallbacks"));
        stats.put("channelsWithoutBatch", sumLong(core, live, priv, "channelsWithoutBatch"));
        stats.put("channels", mergeChannels(core, live, priv));

        // 分引擎明细：排查时能直接看出是核心 / 直播 / 私聊哪条链路
        Map<String, Object> engines = new LinkedHashMap<>();
        engines.put("core", core);
        engines.put("live", live);
        engines.put("private", priv);
        stats.put("engines", engines);

        stats.put("danmaku", danmakuBatcher.stats());
        stats.put("chat", chatBatcher.stats());
        return stats;
    }

    private static long sumLong(Map<String, Object> a, Map<String, Object> b,
                                Map<String, Object> c, String key) {
        return asLong(a.get(key)) + asLong(b.get(key)) + asLong(c.get(key));
    }

    private static int sumInt(Map<String, Object> a, Map<String, Object> b,
                              Map<String, Object> c, String key) {
        return (int) sumLong(a, b, c, key);
    }

    private static long asLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    /** 三个引擎的频道互不重叠，直接合并即可 */
    private static Map<String, Integer> mergeChannels(Map<String, Object> a, Map<String, Object> b,
                                                      Map<String, Object> c) {
        Map<String, Integer> merged = new TreeMap<>();
        for (Map<String, Object> stats : List.of(a, b, c)) {
            Object channels = stats.get("channels");
            if (channels instanceof Map<?, ?> map) {
                map.forEach((channel, count) -> {
                    if (channel instanceof String name && count instanceof Number number) {
                        merged.merge(name, number.intValue(), Integer::sum);
                    }
                });
            }
        }
        return merged;
    }
}
