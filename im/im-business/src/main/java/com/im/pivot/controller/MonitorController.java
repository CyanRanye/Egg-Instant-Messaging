package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.service.MonitorService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

/**
 * 服务监控接口。需携带合法 token 访问
 */
@RestController
@RequestMapping("/api/admin/monitor")
@RequiredArgsConstructor
public class MonitorController {
    private final MonitorService monitorService;

    /** 服务器 CPU / 内存 / 磁盘 / JVM 堆监控 */
    @GetMapping("/server")
    public R<Map<String, Object>> server() {
        return R.ok(monitorService.serverStats());
    }

    /** 各 WebSocket 通道连接数监控 */
    @GetMapping("/ws")
    public R<Map<String, Object>> ws() {
        return R.ok(monitorService.wsStats());
    }

    /** MQ 发送反压监控 */
    @GetMapping("/mq")
    public R<Map<String, Object>> mq() {
        return R.ok(monitorService.mqStats());
    }

    /** 扇出引擎监控 */
    @GetMapping("/fanout")
    public R<Map<String, Object>> fanout() {
        return R.ok(monitorService.fanoutStats());
    }
}
