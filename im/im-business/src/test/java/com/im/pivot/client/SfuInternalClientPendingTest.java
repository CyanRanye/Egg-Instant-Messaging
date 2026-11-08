package com.im.pivot.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.im.pivot.config.RtcProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * SfuInternalClient 的 pending 清理回归：
 * 正常响应、发送异常、超时完成三种结束方式都必须把 requestId 从 pending 中移除，
 * 否则 SFU 抖动/丢响应时会持续泄漏。
 */
class SfuInternalClientPendingTest {

    private SfuInternalClient client;
    private WebSocketSession session;

    @BeforeEach
    void setUp() throws Exception {
        client = new SfuInternalClient(new RtcProperties());
        session = mock(WebSocketSession.class);
        when(session.isOpen()).thenReturn(true);
        setPrivateField(client, "session", session);
    }

    @Test
    void 收到正常响应后pending归零() throws Exception {
        client.request("room-1", "alice", "join", null);
        assertEquals(1, client.pendingSize(), "请求发出后应有一个 pending 条目");

        // 模拟响应到达：正常完成 pending 中保存的那个 future（与 orTimeout 返回的是同一对象）
        firstPendingFuture().complete(null);

        assertEquals(0, client.pendingSize(), "完成后必须移除 pending 条目");
    }

    @Test
    void 发送异常后pending归零() throws Exception {
        doThrow(new IOException("send failed")).when(session).sendMessage(any());

        client.request("room-1", "alice", "join", null);

        assertEquals(0, client.pendingSize(), "发送失败也必须移除 pending 条目");
    }

    @Test
    void 超时完成后pending归零() throws Exception {
        client.request("room-1", "alice", "join", null);
        assertEquals(1, client.pendingSize());

        // 模拟 orTimeout 触发：以超时异常完成 pending future
        firstPendingFuture().completeExceptionally(new TimeoutException("request timeout"));

        assertEquals(0, client.pendingSize(), "超时完成后必须移除 pending 条目");
    }

    private CompletableFuture<JsonNode> firstPendingFuture() throws Exception {
        return pendingMap().values().stream().findFirst()
                .orElseThrow(() -> new AssertionError("pending 中没有请求条目"));
    }

    @SuppressWarnings("unchecked")
    private ConcurrentHashMap<String, CompletableFuture<JsonNode>> pendingMap() throws Exception {
        return (ConcurrentHashMap<String, CompletableFuture<JsonNode>>)
                getPrivateField(client, "pending");
    }

    private static void setPrivateField(Object target, String name, Object value) throws Exception {
        Field field = SfuInternalClient.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Object getPrivateField(Object target, String name) throws Exception {
        Field field = SfuInternalClient.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
}
