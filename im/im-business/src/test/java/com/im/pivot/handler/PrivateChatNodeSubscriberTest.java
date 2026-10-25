package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.DefaultMessage;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class PrivateChatNodeSubscriberTest {

    private final PrivateChatHandler handler = mock(PrivateChatHandler.class);
    private final PrivateChatNodeSubscriber subscriber =
            new PrivateChatNodeSubscriber(handler, new ObjectMapper());

    private DefaultMessage message(String json) {
        return new DefaultMessage("im:private:node:node-1".getBytes(StandardCharsets.UTF_8),
                json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void deliversBatchedPayloads() {
        subscriber.onMessage(message(
                "{\"targetUser\":\"bob\",\"payloads\":[\"p1\",\"p2\"],\"unreadCount\":5}"), null);

        verify(handler).deliverBatchToLocal("bob", List.of("p1", "p2"), 5L);
    }

    @Test
    void deliversSinglePayloadForCompatibility() {
        subscriber.onMessage(message(
                "{\"targetUser\":\"bob\",\"payload\":\"p1\",\"unreadCount\":2}"), null);

        verify(handler).deliverToLocal("bob", "p1", 2L);
    }

    @Test
    void ignoresMalformedEvent() {
        subscriber.onMessage(message("not-json"), null);

        verifyNoInteractions(handler);
    }
}
