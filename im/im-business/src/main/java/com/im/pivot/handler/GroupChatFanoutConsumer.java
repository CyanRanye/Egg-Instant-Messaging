package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.RocketMQConfig;
import com.im.pivot.fanout.WorldFanoutEngine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.annotation.MessageModel;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.annotation.SelectorType;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 群聊消息扩散 RocketMQ 消费者
 * 用于接收并处理群聊消息，包括普通消息、系统消息
 */
@Slf4j
@Component
@RequiredArgsConstructor
@RocketMQMessageListener(
        topic = RocketMQConfig.GROUP_FANOUT_TOPIC,
        consumerGroup = RocketMQConfig.GROUP_FANOUT_CONSUMER_GROUP,
        selectorType = SelectorType.TAG,
        selectorExpression = "MSG || SYSTEM",
        // 广播模式:同组所有节点都收到同一份扩散消息,各自推给本节点群成员
        messageModel = MessageModel.BROADCASTING
)
public class GroupChatFanoutConsumer implements RocketMQListener<MessageExt> {
    private final WorldFanoutEngine fanoutEngine;
    private final ObjectMapper objectMapper;

    /**
     * 处理群聊消息扩散消息
     * 从 RocketMQ 消息中提取群组 ID、消息内容，交给本地扇出引擎异步推送给本节点群成员。
     */
    @Override
    public void onMessage(MessageExt message) {
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        Map<String, Object> msgMap;
        try {
            msgMap = objectMapper.readValue(body, Map.class);
        } catch (Exception e) {
            // 消息体损坏:重试也必然失败,直接确认消费,避免毒丸消息导致反复重试
            log.error("解析群聊扩散RocketMQ消息失败,丢弃该消息: {}", body, e);
            return;
        }

        Long targetGroup = toLong(msgMap.get("targetGroup"));
        String payload = (String) msgMap.get("payload");

        if (targetGroup == null || payload == null || payload.isBlank()) {
            log.warn("群聊扩散RocketMQ消息缺少必要字段,丢弃该消息: {}", body);
            return;
        }

        // 只入队，不在 MQ 消费线程里遍历连接、写 socket；
        // 慢成员由 SessionSink 的有界队列隔离，避免阻塞消费线程和触发整条消息重试。
        fanoutEngine.broadcast("group:" + targetGroup, payload);
    }

    /** Jackson 反序列化 JSON number 可能得到 Integer，统一转 Long */
    private Long toLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).longValue();
        try { return Long.valueOf(value.toString()); } catch (NumberFormatException e) { return null; }
    }
}