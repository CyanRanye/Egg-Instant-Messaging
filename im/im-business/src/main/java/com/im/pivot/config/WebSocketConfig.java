package com.im.pivot.config;

import com.im.pivot.handler.*;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.OnlineUserService;
import com.im.pivot.service.UserKickService;
import com.im.pivot.service.MatchService;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.SensitiveWordService;
import com.im.pivot.interceptor.AuthHandshakeInterceptor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
@Slf4j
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
    private final OnlineUserService onlineUserService;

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
                    // 心跳同时续期在线标记，客户端无需再调 HTTP 心跳接口。
                    // 续期失败（Redis 抖动）不能影响心跳应答，否则会被容器判为空闲而断开。
                    try {
                        String username = usernameOf(session);
                        String deviceId = deviceIdOf(session);
                        // 持续校验设备归属：被顶掉的旧设备即便漏收了登录时的踢人推送，
                        // 最迟在下一次心跳（8 分钟）也会被识别并断开，漏踢自愈。
                        if (onlineUserService.refreshHeartbeat(username, deviceId)
                                == OnlineUserService.HeartbeatResult.DEVICE_MISMATCH) {
                            log.info("[顶号兜底] 心跳发现旧设备连接，断开: username={}", username);
                            kickSession(session);
                        }
                    } catch (Exception e) {
                        log.warn("心跳续期在线状态失败: {}", e.getMessage());
                    }
                    return;
                }
                super.handleMessage(session, message);
            }

            /**
             * 连接建立 = 上线。9 个端点共用这一处，业务 handler 不需要各自维护在线状态。
             * 先执行原 handler（它可能因未认证 / 被顶号而直接关闭连接），关闭了即不标记。
             */
            @Override
            public void afterConnectionEstablished(WebSocketSession session) throws Exception {
                super.afterConnectionEstablished(session);
                if (session.isOpen()) {
                    // 在线状态维护失败不能阻断连接建立，否则 Redis 抖动会导致整个 WS 不可用
                    try {
                        onlineUserService.markOnline(usernameOf(session), deviceIdOf(session));
                    } catch (Exception e) {
                        log.warn("建立连接时标记在线失败: {}", e.getMessage());
                    }
                }
            }

            /**
             * 连接关闭 = 下线。
             *
             * <p>按<b>设备</b>计数递减：该设备归零才判定它离线，且只有它是当前权威设备时
             * 才删除 {@code user:online}。这样被顶掉的旧设备连接全部断开，
             * 也不会误删新设备的在线标记。</p>
             */
            @Override
            public void afterConnectionClosed(WebSocketSession session, org.springframework.web.socket.CloseStatus status)
                    throws Exception {
                try {
                    onlineUserService.markOffline(usernameOf(session), deviceIdOf(session));
                } catch (Exception e) {
                    log.warn("断开连接时清理在线状态失败: {}", e.getMessage());
                } finally {
                    super.afterConnectionClosed(session, status);
                }
            }
        };
    }

    private static String usernameOf(WebSocketSession session) {
        Object value = session.getAttributes().get("username");
        return value == null ? null : value.toString();
    }

    private static String deviceIdOf(WebSocketSession session) {
        Object value = session.getAttributes().get("deviceId");
        return value == null ? null : value.toString();
    }

    /**
     * 顶号兜底：先发一帧 kick 让前端有机会提示，再正常关闭。
     * 与 {@code SessionRegistry#kickUser} 的报文保持一致，前端无需区分来源。
     */
    private static void kickSession(WebSocketSession session) {
        try {
            synchronized (session) {
                if (session.isOpen()) {
                    session.sendMessage(new TextMessage(
                            "{\"type\":\"kick\",\"reason\":\"" + UserKickService.REASON + "\"}"));
                    session.close(org.springframework.web.socket.CloseStatus.NORMAL
                            .withReason(UserKickService.REASON));
                }
            }
        } catch (Exception e) {
            // 连接可能已在关闭中，忽略即可
        }
    }

    /**
     * WS 容器参数。
     *
     * <p><b>缓冲区必须显式配置，代码不做兜底</b>：Tomcat 的 {@code WsFrameBase} 在每次握手时
     * 按这两个值<b>预分配</b> {@code CharBuffer(文本)} 与 {@code ByteBuffer(二进制)}，
     * 与是否收发消息无关。Tomcat 默认值 512KB/1MB 会让每个连接固定吃掉约 2.37MB 堆，
     * 2,000 连接就是 4.7GB —— 这就是世界频道 OOM 的根因。
     * 这里配置为 8KB/8KB，实测每连接约 107KB，2,000 连接约 214MB。</p>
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