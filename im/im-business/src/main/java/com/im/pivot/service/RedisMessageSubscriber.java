package com.im.pivot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.model.CrossNodeMessage;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Redis 消息订阅服务
 */
@Slf4j
@Service
public class RedisMessageSubscriber implements MessageListener {
    private final ObjectMapper objectMapper;
    private final NodeIdentity nodeIdentity;
    private final Map<String, BiConsumer<CrossNodeMessage, String>> handlers = new ConcurrentHashMap<>();

    /**
     * 构造跨节点消息订阅器
     */
    public RedisMessageSubscriber(ObjectMapper objectMapper, NodeIdentity nodeIdentity) {
        this.objectMapper = objectMapper;
        this.nodeIdentity = nodeIdentity;
    }

    /**
     * 注册跨节点消息处理器
     */
    public void registerHandler(String handlerType, BiConsumer<CrossNodeMessage, String> handler) {
        handlers.put(handlerType, handler);
    }

    /**
     * 接收并分发跨节点消息
     */
    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            CrossNodeMessage msg = objectMapper.readValue(message.getBody(), CrossNodeMessage.class);
            if (msg.getSenderNodeId() == null || msg.getSenderNodeId().equals(nodeIdentity.getNodeId())) {
                return;
            }
            BiConsumer<CrossNodeMessage, String> handler = handlers.get(msg.getHandlerType());
            if (handler != null) {
                // 显式 UTF-8：依赖平台默认字符集时，非 UTF-8 环境下中文会乱码
                handler.accept(msg, new String(message.getBody(), StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            log.error("处理跨节点消息失败", e);
        }
    }

    /**
     * 跨节点消息日志辅助
     */
    @PostConstruct
    public void log() {
        log.info("当前节点ID: {}", nodeIdentity.getNodeId());
    }
}