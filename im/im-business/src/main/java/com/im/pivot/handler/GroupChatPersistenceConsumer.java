package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.RocketMQConfig;
import com.im.pivot.entity.ChatGroupMessage;
import com.im.pivot.mq.MqBusyException;
import com.im.pivot.mq.MqChannel;
import com.im.pivot.mq.MqSendGate;
import com.im.pivot.repository.ChatGroupMessageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendCallback;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.annotation.SelectorType;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 群聊消息持久化消费者
 * 消费 GROUP_CHAT 消息:幂等落库(前端 clientId + 群组 唯一键防重) -> 取自增 id
 * -> 组织带 id 的完整 payload -> 发布 GROUP_FANOUT 扩散给所有节点广播。
 * 将写库从发送线程摘出,发送线程只做异步投递(削峰、解耦、抗突发)。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@RocketMQMessageListener(
        topic = RocketMQConfig.GROUP_CHAT_TOPIC,
        consumerGroup = RocketMQConfig.GROUP_MSG_CONSUMER_GROUP,
        selectorType = SelectorType.TAG,
        selectorExpression = "MSG"
)
public class GroupChatPersistenceConsumer implements RocketMQListener<MessageExt> {

    private final ChatGroupMessageRepository messageRepository;
    private final MqSendGate mqSendGate;
    private final ObjectMapper objectMapper;

    @Override
    public void onMessage(MessageExt message) {
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        Map<String, Object> msgMap;
        try {
            msgMap = objectMapper.readValue(body, Map.class);
        } catch (Exception e) {
            // 消息体损坏:重试也必然失败,直接确认消费,避免毒丸消息导致反复重试
            log.error("解析群聊持久化消息失败,丢弃该消息: {}", body, e);
            return;
        }

        Long groupId = toLong(msgMap.get("groupId"));
        Long senderId = toLong(msgMap.get("senderId"));
        // clientId 由前端生成,可能为数字(Date.now())或字符串,Jackson 反序列化后类型不定,统一转字符串
        String clientId = msgMap.get("clientId") == null ? null : String.valueOf(msgMap.get("clientId"));
        String ipRegion = (String) msgMap.get("ipRegion");
        // sender/content/imagePath 类型同样不可信,统一走字符串化
        String sender = msgMap.get("sender") == null ? null : String.valueOf(msgMap.get("sender"));
        String content = msgMap.get("content") == null ? null : String.valueOf(msgMap.get("content"));
        String imagePath = msgMap.get("imagePath") == null ? null : String.valueOf(msgMap.get("imagePath"));

        if (groupId == null || senderId == null) {
            log.warn("群聊持久化消息缺少必要字段,丢弃该消息: {}", body);
            return;
        }

        // 幂等检查:MQ 重试或并发重复消费时,已落库则直接复用,避免重复落库与重复扩散
        if (clientId != null && !clientId.isBlank()) {
            Optional<ChatGroupMessage> exist = messageRepository.findByClientIdAndGroupId(clientId, groupId);
            if (exist.isPresent()) {
                publishFanout(exist.get(), sender, content, imagePath, clientId, ipRegion);
                return;
            }
        }

        ChatGroupMessage chatMessage = new ChatGroupMessage();
        chatMessage.setSenderId(senderId);
        chatMessage.setGroupId(groupId);
        chatMessage.setContent(content);
        chatMessage.setImagePath(imagePath);
        chatMessage.setClientId(clientId);
        chatMessage.setSentTime(LocalDateTime.now());

        try {
            messageRepository.saveAndFlush(chatMessage);
        } catch (DataIntegrityViolationException e) {
            // 唯一索引冲突:并发重复消费,复用已存在记录
            ChatGroupMessage exist = clientId != null
                    ? messageRepository.findByClientIdAndGroupId(clientId, groupId).orElse(null)
                    : null;
            if (exist != null) {
                publishFanout(exist, sender, content, imagePath, clientId, ipRegion);
                return;
            }
            throw new RuntimeException("群聊消息落库唯一冲突且无法定位已存记录,触发MQ重试", e);
        } catch (Exception e) {
            throw new RuntimeException("群聊消息落库失败,触发MQ重试", e);
        }

        publishFanout(chatMessage, sender, content, imagePath, clientId, ipRegion);
    }

    /**
     * 发布 GROUP_FANOUT 扩散消息,payload 携带落库后的消息 id 与前端 clientId
     */
    private void publishFanout(ChatGroupMessage saved, String sender, String content,
                               String imagePath, String clientId, String ipRegion) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("type", "message");
        payload.put("id", saved.getId());
        payload.put("senderId", saved.getSenderId());
        payload.put("sender", sender);
        payload.put("groupId", saved.getGroupId());
        payload.put("content", content);
        payload.put("imagePath", imagePath);
        payload.put("sentTime", saved.getSentTime().toString());
        payload.put("clientId", clientId);
        payload.put("ipRegion", ipRegion);

        Map<String, Object> mqMsg = new HashMap<>();
        mqMsg.put("targetGroup", saved.getGroupId());

        // 序列化失败属于毒丸消息（重试也必然失败），只记录不重投
        String body;
        try {
            // 与既有 fanout 消费者契约一致:payload 为 JSON 字符串,消费端解析出该串后直接推送
            mqMsg.put("payload", objectMapper.writeValueAsString(payload));
            body = objectMapper.writeValueAsString(mqMsg);
        } catch (Exception e) {
            log.error("序列化群聊扩散消息失败, groupId={}, msgId={}", saved.getGroupId(), saved.getId(), e);
            return;
        }

        try {
            mqSendGate.sendAsync(
                    MqChannel.GROUP_FANOUT,
                    RocketMQConfig.GROUP_FANOUT_TOPIC + ":" + RocketMQConfig.TAG_MSG,
                    body,
                    new SendCallback() {
                        @Override
                        public void onSuccess(SendResult sendResult) {
                        }
                        @Override
                        public void onException(Throwable e) {
                            log.error("发布群聊扩散消息到RocketMQ失败, groupId={}, msgId={}", saved.getGroupId(), saved.getId(), e);
                        }
                    }
            );
        } catch (MqBusyException e) {
            // 扇出通道打满：消息已落库但还没扩散出去，必须抛出让 MQ 重投（带退避），
            // 不能像其它通道那样直接丢弃，否则群成员永远收不到这条实时推送
            log.warn("群聊扇出通道繁忙, 触发MQ重试: groupId={}, msgId={}, inFlight={}/{}",
                    saved.getGroupId(), saved.getId(), e.getInFlight(), e.getPermits());
            throw e;
        } catch (Exception e) {
            log.error("发布群聊扩散消息失败, 触发MQ重试: groupId={}, msgId={}", saved.getGroupId(), saved.getId(), e);
            throw new RuntimeException("群聊扩散消息发布失败,触发MQ重试", e);
        }
    }

    /** Jackson 反序列化 JSON number 可能得到 Integer,统一转 Long */
    private Long toLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).longValue();
        try { return Long.valueOf(value.toString()); } catch (NumberFormatException e) { return null; }
    }
}