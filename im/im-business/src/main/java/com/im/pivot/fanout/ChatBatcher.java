package com.im.pivot.fanout;

import com.im.pivot.model.LiveStreamMessage;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.util.Map;

/**
 * 直播间消息的合批器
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
