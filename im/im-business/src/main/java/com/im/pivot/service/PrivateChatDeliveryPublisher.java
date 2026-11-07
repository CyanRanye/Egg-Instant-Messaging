package com.im.pivot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/**
 * 私聊消息按“接收方所在节点”投递

 * 通过 UserNodeRegistry 查到目标节点，然后 publish 到 im:private:node:{nodeId}，
 * 目标节点上的 PrivateChatNodeSubscriber 只处理本节点用户。
 * 也避免把每条私聊广播到所有节点。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PrivateChatDeliveryPublisher {

    public static final String NODE_CHANNEL_PREFIX = "im:private:node:";

    private final StringRedisTemplate redisTemplate;
    private final UserNodeRegistry userNodeRegistry;
    private final ObjectMapper objectMapper;

    /**
     * @param unreadCount 接收方最新总未读数；null/负数表示未取到，客户端可自行刷新
     */
    public void publish(String targetUser, String payload, Long unreadCount) {
        publishBatch(targetUser, java.util.List.of(payload), unreadCount);
    }

    /** 同一接收方的多条消息合并成一次 Redis 发布 */
    public void publishBatch(String targetUser, java.util.List<String> payloads, Long unreadCount) {
        if (payloads == null || payloads.isEmpty()) {
            return;
        }
        String nodeId = userNodeRegistry.lookup(targetUser);
        if (nodeId == null || nodeId.isBlank()) {
            /**
             * 接收方离线：消息已落库，上线后走离线拉取
             */
            return;
        }
        publishToNode(nodeId, targetUser, payloads, unreadCount);
    }

    /**
     * 定向发布到指定节点。路由表已命中时由调用方直接传入 nodeId，
     * 避免 lookup 与发布之间注册过期造成的窗口。
     */
    public void publishToNode(String nodeId, String targetUser, java.util.List<String> payloads, Long unreadCount) {
        if (payloads == null || payloads.isEmpty() || nodeId == null || nodeId.isBlank()) {
            return;
        }
        Map<String, Object> event = new HashMap<>();
        event.put("targetUser", targetUser);
        event.put("payloads", payloads);
        if (unreadCount != null && unreadCount >= 0) {
            event.put("unreadCount", unreadCount);
        }
        sendEvent(nodeId, event);
    }

    /**
     * 聚合投递条目：同一目标用户的一批 payload。
     *
     * <p>{@code ack} 标记这批 payload 是落库回执。回执和消息共用这条链路，但投不到时的
     * 后果不同：消息可以等客户端拉历史，回执丢了就永远丢了。下游据此决定要不要走广播兜底。</p>
     */
    public record Item(String targetUser, java.util.List<String> payloads, Long unreadCount, boolean ack) {

        /** 兼容旧调用：默认按消息帧处理 */
        public Item(String targetUser, java.util.List<String> payloads, Long unreadCount) {
            this(targetUser, payloads, unreadCount, false);
        }
    }

    /**
     * 一个节点一次发布：把发往该节点所有用户的帧合并成一条 Redis 消息。
     *
     * <p>每个目标用户各发一次 publish 时，端到端每批要发数百次，全部压在
     * 消费线程与 Redis 单连接上，直接造成「下行投递抢走 ack 的通道」。
     * 合并后每批每节点只有一次往返。</p>
     */
    public void publishToNodeBatch(String nodeId, java.util.List<Item> items) {
        if (items == null || items.isEmpty() || nodeId == null || nodeId.isBlank()) {
            return;
        }
        Map<String, Object> event = new HashMap<>();
        event.put("items", items.stream().map(item -> {
            Map<String, Object> one = new HashMap<>(3);
            one.put("targetUser", item.targetUser());
            one.put("payloads", item.payloads());
            if (item.ack()) {
                one.put("ack", true);
            }
            if (item.unreadCount() != null && item.unreadCount() >= 0) {
                one.put("unreadCount", item.unreadCount());
            }
            return one;
        }).toList());
        sendEvent(nodeId, event);
    }

    /**
     * 推送私聊事件
     */
    private void sendEvent(String nodeId, Map<String, Object> event) {
        try {
            String json = objectMapper.writeValueAsString(event);
            redisTemplate.convertAndSend(NODE_CHANNEL_PREFIX + nodeId, json);
        } catch (Exception e) {
            /**
             * 抛出让持久化消费者触发 MQ 重试，避免实时消息被静默丢弃
             */
            throw new IllegalStateException("私聊投递到节点失败: node=" + nodeId, e);
        }
    }
}
