package com.im.pivot;

import jakarta.websocket.server.ServerContainer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import static org.mockito.Mockito.mock;

@TestConfiguration
public class TestWebSocketConfig {
    @Bean
    public ServerContainer serverContainer() {
        return mock(ServerContainer.class);
    }
}