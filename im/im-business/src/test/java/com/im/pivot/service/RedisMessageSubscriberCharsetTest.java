package com.im.pivot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.model.CrossNodeMessage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.DefaultMessage;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * P2-2 回归：跨节点消息必须按 UTF-8 显式解码，不能依赖平台默认字符集。
 */
class RedisMessageSubscriberCharsetTest {

    private static final String LOCAL_NODE = "node-1";
    private static final String HANDLER_TYPE = "temporary_chat";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final NodeIdentity nodeIdentity = mock(NodeIdentity.class);
    private RedisMessageSubscriber subscriber;

    @BeforeEach
    void setUp() {
        when(nodeIdentity.getNodeId()).thenReturn(LOCAL_NODE);
        subscriber = new RedisMessageSubscriber(objectMapper, nodeIdentity);
    }

    private DefaultMessage message(CrossNodeMessage msg) throws Exception {
        return new DefaultMessage(
                "im:cross".getBytes(StandardCharsets.UTF_8),
                objectMapper.writeValueAsBytes(msg));
    }

    /** 中文 + emoji 原样透传（raw 与解析后的 payload 均正确） */
    @Test
    void rawPayloadIsDecodedAsUtf8() throws Exception {
        String payload = "你好，世界 🙂🚀";
        AtomicReference<String> raw = new AtomicReference<>();
        AtomicReference<CrossNodeMessage> received = new AtomicReference<>();
        subscriber.registerHandler(HANDLER_TYPE, (msg, body) -> {
            received.set(msg);
            raw.set(body);
        });

        subscriber.onMessage(message(new CrossNodeMessage(
                "node-2", HANDLER_TYPE, "bob", null, payload)), null);

        assertEquals(payload, received.get().getMessagePayload());
        // raw 是解码后的原始 JSON：中文必须原样出现（序列化器可能把 emoji 转成 Unicode 转义）
        assertTrue(raw.get().contains("你好，世界"), "raw 应包含原始 UTF-8 文本: " + raw.get());
        // 完整 JSON 中中文不能被替换成乱码字符
        assertFalse(raw.get().contains("\uFFFD"), "出现 UTF-8 替换符说明解码有损");
    }

    /** 同节点消息仍被跳过，不触发 handler */
    @Test
    void sameNodeMessageIsSkipped() throws Exception {
        AtomicBoolean invoked = new AtomicBoolean(false);
        subscriber.registerHandler(HANDLER_TYPE, (msg, body) -> invoked.set(true));

        subscriber.onMessage(message(new CrossNodeMessage(
                LOCAL_NODE, HANDLER_TYPE, "bob", null, "中文")), null);

        assertFalse(invoked.get());
    }

    /** 未注册的 handler 类型不报错、不抛异常 */
    @Test
    void unknownHandlerTypeIsIgnored() throws Exception {
        subscriber.onMessage(message(new CrossNodeMessage(
                "node-2", "unknown", "bob", null, "中文")), null);
    }
}
