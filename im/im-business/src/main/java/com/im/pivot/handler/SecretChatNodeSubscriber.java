package com.im.pivot.handler;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 密聊跨节点投递订阅器：只订阅 {@code im:secret:node:{本节点ID}}。
 *
 * <p>收到事件后交给 {@link SecretChatHandler#deliverFromNode} 推送到本节点该用户的所有连接。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SecretChatNodeSubscriber implements MessageListener {

    private final ObjectMapper objectMapper;
    private final SecretChatHandler secretChatHandler;

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            String json = new String(message.getBody(), StandardCharsets.UTF_8);
            Map<String, Object> event = objectMapper.readValue(json, new TypeReference<>() {});
            String targetUser = event.get("targetUser") == null ? null : event.get("targetUser").toString();
            if (targetUser == null || !(event.get("payload") instanceof Map<?, ?> payload)) {
                return;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> frame = (Map<String, Object>) payload;
            secretChatHandler.deliverFromNode(targetUser, frame);
        } catch (Exception e) {
            log.warn("解析密聊跨节点投递消息失败: {}", e.getMessage());
        }
    }
}
