package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.service.PrivateAckMetrics;
import com.im.pivot.service.RedisMessagePublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * 本节点的私聊投递订阅者。
 *
 * <p>只订阅 {@code im:private:node:{本节点ID}}，收到持久化消费者发来的事件后，
 * 找到本节点上的目标用户 WebSocketSession 并推送。</p>
 *
 * <p><b>回执为什么要单独兜底：</b>消息帧和 ack 帧共用这条链路，但「本节点没有该用户连接」
 * 这个情况的后果完全不同——消息可以等客户端拉历史补回来，ack 丢了就是永久丢失，发送方
 * 界面上一直转圈。而路由表在多连接（页面 + 弹窗 + 多标签页）场景下只记录最后写入的节点，
 * 会出现「路由指向 A、连接实际在 B」的错配，此时 ack 到 A 就被静默丢弃。</p>
 *
 * <p>因此 ack 帧在本节点投不到时，追加一次广播兜底（与「路由缺失」分支的处理保持一致），
 * 由全网各节点各自判断是否持有该发送者的连接。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PrivateChatNodeSubscriber implements MessageListener {

    private static final String ACK_CHANNEL = "private_ack";

    private final PrivateChatHandler privateChatHandler;
    private final ObjectMapper objectMapper;
    private final RedisMessagePublisher redisMessagePublisher;
    private final PrivateAckMetrics ackMetrics;

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        try {
            Map<String, Object> event = objectMapper.readValue(body, Map.class);

            // 聚合格式：一条事件带多个目标用户（每批每节点只发一次）
            Object items = event.get("items");
            if (items instanceof List<?> list) {
                for (Object one : list) {
                    if (one instanceof Map<?, ?> item) {
                        deliverOne(item);
                    }
                }
                return;
            }

            // 单用户格式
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
        boolean ack = Boolean.TRUE.equals(event.get("ack"));

        Long unreadCount = null;
        Object count = event.get("unreadCount");
        if (count instanceof Number number) {
            unreadCount = number.longValue();
        }

        Object payloads = event.get("payloads");
        if (payloads instanceof List<?> list) {
            List<String> payloadList = list.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .toList();
            boolean delivered = privateChatHandler.deliverBatchToLocal(targetUser, payloadList, unreadCount);
            fallbackIfAckMissed(targetUser, ack, delivered, payloadList);
            return;
        }

        String payload = (String) event.get("payload");
        if (payload != null) {
            boolean delivered = privateChatHandler.deliverToLocal(targetUser, payload, unreadCount);
            fallbackIfAckMissed(targetUser, ack, delivered, List.of(payload));
        }
    }

    /**
     * ack 帧在本节点投不到时转广播兜底。
     *
     * <p>只在 ack 上做：消息帧投不到属于「接收方不在这台」，客户端上线后会拉历史，
     * 广播反而会造成跨节点重复投递。</p>
     */
    private void fallbackIfAckMissed(String targetUser, boolean ack, boolean delivered, List<String> payloads) {
        if (delivered || !ack || payloads.isEmpty()) {
            return;
        }
        ackMetrics.onAckLocalMiss();
        for (String payload : payloads) {
            try {
                redisMessagePublisher.publishToUser(ACK_CHANNEL, targetUser, payload);
            } catch (Exception e) {
                // 广播失败不抛出：消息已落库，抛出去会让整批重复消费
                log.warn("落库回执广播兜底失败: user={}, error={}", targetUser, e.getMessage());
            }
        }
    }
}
