package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 本节点的私聊投递订阅者。
 *
 * 只订阅 im:private:node:{本节点ID}，收到持久化消费者发来的事件后，
 * 找到本节点上的接收方 WebSocketSession 并推送。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PrivateChatNodeSubscriber implements MessageListener {

    private final PrivateChatHandler privateChatHandler;
    private final ObjectMapper objectMapper;

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        try {
            Map<String, Object> event = objectMapper.readValue(body, Map.class);

            // 聚合格式：一条事件带多个目标用户（每批每节点只发一次）
            Object items = event.get("items");
            if (items instanceof java.util.List<?> list) {
                for (Object one : list) {
                    if (one instanceof Map<?, ?> item) {
                        deliverOne(item);
                    }
                }
                return;
            }

            // 单用户格式（兼容旧版本发布端）
            deliverOne(event);
        } catch (Exception e) {
            log.warn("处理私聊节点投递事件失败: {}", e.getMessage());
        }
    }

    private void deliverOne(Map<?, ?> event) {
        String targetUser = (String) event.get("targetUser");
        if (targetUser == null) {
            return;
        }
        Long unreadCount = null;
        Object count = event.get("unreadCount");
        if (count instanceof Number number) {
            unreadCount = number.longValue();
        }

        Object payloads = event.get("payloads");
        if (payloads instanceof java.util.List<?> list) {
            java.util.List<String> payloadList = list.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .toList();
            privateChatHandler.deliverBatchToLocal(targetUser, payloadList, unreadCount);
            return;
        }

        String payload = (String) event.get("payload");
        if (payload != null) {
            privateChatHandler.deliverToLocal(targetUser, payload, unreadCount);
        }
    }
}
