package com.im.pivot.fanout;

import com.im.pivot.model.LiveStreamMessage;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 直播间消息（聊天列表）的合批器。
 *
 * <p>与弹幕合批器的区别只在参数与帧类型：
 * <ul>
 *   <li><b>弹幕</b>（{@link DanmakuBatcher}）：低预算（默认 300 条/秒/房间），洪峰时按比例随机丢弃，
 *       只发给开启了弹幕的观众；</li>
 *   <li><b>直播间消息</b>（本类）：高预算（默认 600 条/秒/房间），
 *       低于阈值全量下发，超过阈值随机采样（不区分刷屏与正常互动）；
 *       主播消息同样绕过采样。房间内所有人（含主播）都订阅这条通道。</li>
 * </ul>
 *
 * <p>一条用户发言会同时进入两条通道：聊天列表拿到的是高保真的那份，
 * 飘屏拿到的是被采样后的那份。两者互不影响 —— 关闭弹幕的人只是退订飘屏通道，
 * 聊天列表照常接收。</p>
 */
@Component
public class ChatBatcher {

    private final DanmakuBatcher delegate;

    public ChatBatcher(
            @Value("${live.chat.flush-interval-ms:50}") int flushIntervalMs,
            @Value("${live.chat.max-msg-per-sec:600}") int maxMsgPerSec,
            @Value("${live.chat.max-per-frame:40}") int maxPerFrame,
            @Value("${live.chat.max-buffered-per-window:512}") int maxBufferedPerWindow) {
        this.delegate = new DanmakuBatcher(
                flushIntervalMs, maxMsgPerSec, maxPerFrame, maxBufferedPerWindow, "chat_batch");
    }

    @PostConstruct
    public void start() {
        delegate.start();
    }

    @PreDestroy
    public void stop() {
        delegate.stop();
    }

    public void setFrameSink(DanmakuBatcher.FrameSink sink) {
        delegate.setFrameSink(sink);
    }

    public long offer(String roomId, LiveStreamMessage message, boolean priority) {
        return delegate.offer(roomId, message, priority);
    }

    public void removeRoom(String roomId) {
        delegate.removeRoom(roomId);
    }

    public Map<String, Object> stats() {
        return delegate.stats();
    }
}
