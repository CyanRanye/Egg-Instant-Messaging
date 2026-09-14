package com.im.pivot.client;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * SFU 服务端（Node）主动事件回调：(roomId, username, type, data)
 * 由 LiveStreamHandler 注册，收到事件后路由回对应 WebSocket session
 */
@FunctionalInterface
public interface SfuEventConsumer {
    void accept(String roomId, String username, String type, JsonNode data);
}