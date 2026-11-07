package com.im.gateway.metrics;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 网关数据面指标出口。
 *
 */
@RestController
@RequestMapping("/internal")
public class WsMetricsController {

    private final WsFrameMetrics metrics;

    public WsMetricsController(WsFrameMetrics metrics) {
        this.metrics = metrics;
    }

    @GetMapping("/ws-metrics")
    public Map<String, Object> wsMetrics() {
        return metrics.snapshot();
    }
}
