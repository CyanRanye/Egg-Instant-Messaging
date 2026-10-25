package com.im.pivot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PrivateChatDeliveryPublisherTest {

    @Test
    void publishesToTargetNodeChannel() throws Exception {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        UserNodeRegistry registry = mock(UserNodeRegistry.class);
        when(registry.lookup("bob")).thenReturn("node-1");
        ObjectMapper mapper = new ObjectMapper();

        new PrivateChatDeliveryPublisher(redis, registry, mapper)
                .publish("bob", "{\"type\":\"message\"}", 5L);

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(redis).convertAndSend(org.mockito.ArgumentMatchers.eq("im:private:node:node-1"),
                body.capture());
        Map<?, ?> event = mapper.readValue(body.getValue(), Map.class);
        assertEquals("bob", event.get("targetUser"));
        assertEquals(java.util.List.of("{\"type\":\"message\"}"), event.get("payloads"));
        assertEquals(5, event.get("unreadCount"));
    }

    @Test
    void skipsOfflineUser() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        UserNodeRegistry registry = mock(UserNodeRegistry.class);
        when(registry.lookup("bob")).thenReturn(null);

        new PrivateChatDeliveryPublisher(redis, registry, new ObjectMapper())
                .publish("bob", "{}", 1L);

        verify(redis, never()).convertAndSend(any(String.class), any(Object.class));
    }
}
