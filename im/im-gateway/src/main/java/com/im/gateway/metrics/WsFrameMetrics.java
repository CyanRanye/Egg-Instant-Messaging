package com.im.gateway.metrics;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 网关 WebSocket 帧级指标。
 */
@Component
public class WsFrameMetrics {

    /** 升级成功的 WebSocket 连接数（累计） */
    private final AtomicLong upgrades = new AtomicLong();
    /** 上行：客户端发来的数据帧数与字节数 */
    private final AtomicLong framesIn = new AtomicLong();
    private final AtomicLong bytesIn = new AtomicLong();
    /** 下行：发给客户端的数据帧数与字节数 */
    private final AtomicLong framesOut = new AtomicLong();
    private final AtomicLong bytesOut = new AtomicLong();
    /** 控制帧（ping/pong/close），与数据帧分开看，避免心跳干扰帧率判断 */
    private final AtomicLong controlFramesIn = new AtomicLong();
    private final AtomicLong controlFramesOut = new AtomicLong();

    public void onUpgrade() {
        upgrades.incrementAndGet();
    }

    public void onDataIn(int bytes) {
        framesIn.incrementAndGet();
        bytesIn.addAndGet(bytes);
    }

    public void onDataOut(int bytes) {
        framesOut.incrementAndGet();
        bytesOut.addAndGet(bytes);
    }

    public void onControlIn() {
        controlFramesIn.incrementAndGet();
    }

    public void onControlOut() {
        controlFramesOut.incrementAndGet();
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("upgrades", upgrades.get());
        Map<String, Object> up = new LinkedHashMap<>();
        up.put("frames", framesIn.get());
        up.put("bytes", bytesIn.get());
        up.put("controlFrames", controlFramesIn.get());
        Map<String, Object> down = new LinkedHashMap<>();
        down.put("frames", framesOut.get());
        down.put("bytes", bytesOut.get());
        down.put("controlFrames", controlFramesOut.get());
        out.put("uplink", up);
        out.put("downlink", down);
        return out;
    }
}
