package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.monitor.ServerMonitor;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.mq.MqSendGate;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

/**
 * 服务监控接口。需携带合法 token 访问
 */
@RestController
@RequestMapping("/api/monitor")
@RequiredArgsConstructor
public class MonitorController {
    private final ServerMonitor serverMonitor;
    private final SessionRegistry sessionRegistry;
    private final MqSendGate mqSendGate;
    private final WorldFanoutEngine fanoutEngine;

    /** 服务器 CPU / 内存 / 磁盘 / JVM 堆监控 */
    @GetMapping("/server")
    public R<Map<String, Object>> server() {
        return R.ok(serverMonitor.stats());
    }

    /** 各 WebSocket 通道连接数监控 */
    @GetMapping("/ws")
    public R<Map<String, Object>> ws() {
        return R.ok(sessionRegistry.report());
    }

    /**
     * MQ 发送反压监控：每个通道的许可数、在途量、成功率、拒绝率与发送时延分位。
     * 压测时优先看 private-persist 的 rejectRatePercent 与 p99Ms。
     */
    @GetMapping("/mq")
    public R<Map<String, Object>> mq() {
        return R.ok(mqSendGate.snapshot());
    }

    /**
     * 扇出引擎监控：连接数、已投递帧数、各频道订阅数，以及两级丢弃计数。
     *
     * <p>{@code sinkFramesDropped} 涨说明客户端消费不过来（单连接发送队列溢出），
     * {@code shardTasksDropped} 涨说明分片 dispatcher 追不上生产速度。
     * 压测群聊/世界频道时两者都必须为 0 才算扇出链路健康。</p>
     */
    @GetMapping("/fanout")
    public R<Map<String, Object>> fanout() {
        return R.ok(fanoutEngine.stats());
    }
}