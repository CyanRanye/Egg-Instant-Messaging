package com.im.pivot.config;

import com.im.pivot.handler.*;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.MatchService;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.SensitiveWordService;
import com.im.pivot.interceptor.AuthHandshakeInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

/**
 * WebSocket配置
 */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {
    private final GroupChatWebSocketHandler groupChatHandler;
    private final ChatWebSocketHandler chatHandler;
    private final PrivateChatHandler privateChatHandler;
    private final MatchService matchService;
    private final TemporaryChatHandler temporaryChatHandler;
    private final VoiceChatHandler voiceChatHandler;
    private final LocationShareHandler locationShareHandler;
    private final LiveStreamHandler liveStreamHandler;
    private final RemoteControlHandler remoteControlHandler;
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    private final SensitiveWordService sensitiveWordService;
    private final AuthHandshakeInterceptor authHandshakeInterceptor;
    private final IpRegionService ipRegionService;

    /**
     * 注册WebSocket处理程序
     */
    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // 世界大厅配置
        registry.addHandler(chatHandler, "/wss/chat")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 私聊配置
        registry.addHandler(privateChatHandler, "/wss/private-chat")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 群聊配置:注入单例 handler,保证 WebSocket 端点与 GroupChatFanoutConsumer 共享同一会话集合
        registry.addHandler(groupChatHandler, "/wss/group-chat")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 聊天匹配配置
        AnonymousChatHandler anonymousChatHandler = new AnonymousChatHandler(matchService, redisMessagePublisher, redisMessageSubscriber, ipRegionService, sensitiveWordService);
        registry.addHandler(anonymousChatHandler, "/wss/anonymous-chat")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 聊天室配置
        registry.addHandler(temporaryChatHandler, "/wss/lts-chat")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 语音通话配置
        registry.addHandler(voiceChatHandler, "/wss/voice-chat")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 位置共享配置
        registry.addHandler(locationShareHandler, "/wss/location-share")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 直播流配置
        registry.addHandler(liveStreamHandler, "/wss/live-stream")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 远程控屏配置
        registry.addHandler(remoteControlHandler, "/wss/remote-control")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
    }

    /**
     * WS 容器参数。
     * text/binary buffer 是“每个 session 预分配”的，1MB 时 5k 连接就会吃掉约 5GB 堆，
     * 纯文本聊天 64KB 足够，需要传大帧的端点可单独调大。
     */
    @Bean
    public ServletServerContainerFactoryBean createWebSocketContainer(
            // 文本消息最大缓冲区大小，默认 500KB
            @Value("${ws.max-text-buffer-size:524288}") int maxTextBufferSize,
            // 二进制消息最大缓冲区大小
            @Value("${ws.max-binary-buffer-size:1048576}") int maxBinaryBufferSize) {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        container.setMaxTextMessageBufferSize(maxTextBufferSize);
        container.setMaxBinaryMessageBufferSize(maxBinaryBufferSize);
        // 2 小时无任何 WS 帧即关闭；世界频道客户端断线后会自动重连。
        container.setMaxSessionIdleTimeout(2 * 60 * 60 * 1000L);
        container.setAsyncSendTimeout(10000L);
        return container;
    }
}