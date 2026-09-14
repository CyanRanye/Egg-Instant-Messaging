package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.config.RocketMQConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.annotation.SelectorType;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 私聊消息 RocketMQ 消费者
 * 用于接收并处理私聊消息，包括普通消息、撤回消息、正在输入等
 */
@Slf4j
@Component
@RequiredArgsConstructor
@RocketMQMessageListener(
        topic = RocketMQConfig.PRIVATE_CHAT_TOPIC,
        consumerGroup = RocketMQConfig.PRIVATE_CHAT_CONSUMER_GROUP,
        selectorType = SelectorType.TAG,
        selectorExpression = "MSG || RECALL || TYPING"
)
public class PrivateChatRocketMQConsumer implements RocketMQListener<MessageExt> {

    private final PrivateChatHandler privateChatHandler;
    private final ObjectMapper objectMapper;
    private final NodeIdentity nodeIdentity;

    @Override
    public void onMessage(MessageExt message) {
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        Map<String, Object> msgMap;
        try {
            msgMap = objectMapper.readValue(body, Map.class);
        } catch (Exception e) {
            // 消息体损坏:重试也必然失败,直接确认消费,避免毒丸消息导致反复重试
            log.error("解析私聊RocketMQ消息失败,丢弃该消息: {}", body, e);
            return;
        }

        String targetUser = (String) msgMap.get("targetUser");
        String payload = (String) msgMap.get("payload");
        String senderNodeId = (String) msgMap.get("senderNodeId");

        if (targetUser == null || payload == null) {
            log.warn("私聊RocketMQ消息缺少必要字段,丢弃该消息: {}", body);
            return;
        }

        // 跳过本节点发送的消息（已在handleMessage中本地推送过）
        if (senderNodeId != null && senderNodeId.equals(nodeIdentity.getNodeId())) {
            return;
        }

        WebSocketSession session = privateChatHandler.getSession(targetUser);
        if (session != null && session.isOpen()) {
            try {
                synchronized (session) {
                    session.sendMessage(new TextMessage(payload));
                }
            } catch (Exception e) {
                // 跳过异常(如连接正在关闭)可能是瞬时的,抛出以触发RocketMQ重试,
                // 避免推送失败被静默吞掉导致实时消息遗漏
                throw new RuntimeException("推送私聊消息给 " + targetUser + " 失败,触发MQ重试", e);
            }
        } else {
            // 接收方离线:消息已落库,上线后走历史拉取,无需重试
            log.debug("接收方 {} 不在本节点或已离线,跳过当前推送", targetUser);
        }
    }
}