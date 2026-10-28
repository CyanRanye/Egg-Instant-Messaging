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
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

/**
 * WebSocket配置
 */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

    /** 无读写活动超过该时长，容器关闭连接；客户端心跳间隔 8 分钟，留 2 分钟余量 */
    private static final long SESSION_IDLE_TIMEOUT_MS = 10 * 60 * 1000L;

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
        registry.addHandler(withHeartbeat(chatHandler), "/wss/chat")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 私聊配置
        registry.addHandler(withHeartbeat(privateChatHandler), "/wss/private-chat")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 群聊配置:注入单例 handler,保证 WebSocket 端点与 GroupChatFanoutConsumer 共享同一会话集合
        registry.addHandler(withHeartbeat(groupChatHandler), "/wss/group-chat")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 聊天匹配配置
        AnonymousChatHandler anonymousChatHandler = new AnonymousChatHandler(matchService, redisMessagePublisher, redisMessageSubscriber, ipRegionService, sensitiveWordService);
        registry.addHandler(withHeartbeat(anonymousChatHandler), "/wss/anonymous-chat")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 聊天室配置
        registry.addHandler(withHeartbeat(temporaryChatHandler), "/wss/lts-chat")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 语音通话配置
        registry.addHandler(withHeartbeat(voiceChatHandler), "/wss/voice-chat")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 位置共享配置
        registry.addHandler(withHeartbeat(locationShareHandler), "/wss/location-share")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 直播流配置
        registry.addHandler(withHeartbeat(liveStreamHandler), "/wss/live-stream")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
        // 远程控屏配置
        registry.addHandler(withHeartbeat(remoteControlHandler), "/wss/remote-control")
                .setAllowedOriginPatterns("https://*:5173")
                .addInterceptors(authHandshakeInterceptor);
    }

    /**
     * 给每个 WebSocket 端点套一层心跳装饰器。
     *
     * <p>客户端每 8 分钟发一次 {@code __ping__}，这里在进入业务 handler 之前拦下并回 pong，
     * 避免 {@code __ping__} 被当成聊天内容广播出去，也避免私聊/群聊 handler 把它当 JSON 解析失败而关连接。</p>
     */
    private WebSocketHandler withHeartbeat(WebSocketHandler delegate) {
        return new WebSocketHandlerDecorator(delegate) {
            @Override
            public void handleMessage(WebSocketSession session, WebSocketMessage<?> message) throws Exception {
                if (message instanceof TextMessage text && WsHeartbeat.isPing(text.getPayload())) {
                    WsHeartbeat.reply(session);
                    return;
                }
                super.handleMessage(session, message);
            }
        };
    }

    /**
     * WS 容器参数。
     *
     * <p><b>缓冲区必须显式配置，代码不再兜底</b>：Tomcat 的 {@code WsFrameBase} 在每次握手时
     * 按这两个值<b>预分配</b> {@code CharBuffer(文本)} 与 {@code ByteBuffer(二进制)}，
     * 与是否收发消息无关。历史上默认值 512KB/1MB 让每个连接固定吃掉约 2.37MB 堆，
     * 2,000 连接就是 4.7GB —— 这就是世界频道 OOM 的根因。
     * 现在配置为 8KB/8KB，实测每连接约 107KB，2,000 连接约 214MB。</p>
     *
     * <p>注意这两个值同时是<b>单条消息上限</b>：超出会抛 {@code MessageTooBigException} 并关闭连接。
     * 前端聊天框已限制 2K 字（UTF-16 计 2000 char），8KB 有 4 倍余量；图片走 HTTP 上传，
     * WS 只传路径字符串，不需要大二进制帧。业务上真要放大帧时再调大配置。</p>
     */
    @Bean
    public ServletServerContainerFactoryBean createWebSocketContainer(
            @Value("${ws.max-text-buffer-size}") int maxTextBufferSize,
            @Value("${ws.max-binary-buffer-size}") int maxBinaryBufferSize) {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        container.setMaxTextMessageBufferSize(maxTextBufferSize);
        container.setMaxBinaryMessageBufferSize(maxBinaryBufferSize);
        // 10 分钟无任何读写即关闭，回收僵尸连接占用的缓冲区；客户端每 8 分钟发一次心跳维持
        container.setMaxSessionIdleTimeout(SESSION_IDLE_TIMEOUT_MS);
        container.setAsyncSendTimeout(10000L);
        return container;
    }
}