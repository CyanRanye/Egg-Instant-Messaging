package com.im.pivot.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 私聊落库回执（ack）投递指标。
 *
 */
@Slf4j
@Component
public class PrivateAckMetrics {

    /** 构建出的 ack 帧总数（落库成功即计一次） */
    private final AtomicLong ackFramesBuilt = new AtomicLong();
    /** 定向投递到节点后，本节点找不到发送者连接、转走广播兜底的次数 */
    private final AtomicLong ackLocalMiss = new AtomicLong();
    /** 广播兜底后在某节点成功推送到会话的次数 */
    private final AtomicLong ackBroadcastDelivered = new AtomicLong();
    /** 本地推送时因写失败而把会话从内存表摘除的次数 */
    private final AtomicLong sessionEvictedOnError = new AtomicLong();

    public void onAckBuilt(int count) {
        if (count > 0) {
            ackFramesBuilt.addAndGet(count);
        }
    }

    public void onAckLocalMiss() {
        ackLocalMiss.incrementAndGet();
    }

    public void onAckBroadcastDelivered() {
        ackBroadcastDelivered.incrementAndGet();
    }

    public void onSessionEvicted() {
        sessionEvictedOnError.incrementAndGet();
    }

    /** 供 /api/admin/monitor/mq 输出 */
    public Map<String, Object> snapshot() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ackFramesBuilt", ackFramesBuilt.get());
        out.put("ackLocalMiss", ackLocalMiss.get());
        out.put("ackBroadcastDelivered", ackBroadcastDelivered.get());
        out.put("sessionEvictedOnError", sessionEvictedOnError.get());
        return out;
    }
}
