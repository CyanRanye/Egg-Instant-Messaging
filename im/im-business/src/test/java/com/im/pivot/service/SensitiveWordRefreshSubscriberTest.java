package com.im.pivot.service;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.DefaultMessage;

import java.nio.charset.StandardCharsets;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 敏感词刷新订阅器单测
 */
class SensitiveWordRefreshSubscriberTest {

    @Test
    void reloadsWordTableWhenRefreshMessageArrives() {
        SensitiveWordService sensitiveWordService = mock(SensitiveWordService.class);
        SensitiveWordRefreshSubscriber subscriber = new SensitiveWordRefreshSubscriber(sensitiveWordService);

        DefaultMessage message = new DefaultMessage(
                SensitiveWordRefreshPublisher.CHANNEL.getBytes(StandardCharsets.UTF_8),
                "1700000000000:node-1".getBytes(StandardCharsets.UTF_8));

        subscriber.onMessage(message, null);

        verify(sensitiveWordService).reload();
    }
}
