package com.im.pivot.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.RtcProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * SFU 内部通道客户端
 *  - 与 sfu-server（mediasoup）维持一条长连接，断线自动指数退避重连
 *  - 将客户端的媒体信令以请求-响应方式转发给 sfu-server，并按内部 requestId 匹配应答
 *  - 将 sfu-server 主动推送的事件（new_producer / stream_ended 等）回调给业务层
 * 客户端 session 与房间的归属关系完全由 LiveStreamHandler 维护。
 *
 * <p><b>TRTC 模式下本客户端完全不启动</b>：不建连、不重连、不转发。
 * 判断依据是 im.rtc.mode（与前端媒体面开关同源），因此在 TRTC 部署里
 * sfu-server 可以不启动，也不会在启动日志里看到反复重连的告警。
 */
@Slf4j
public class SfuInternalClient extends AbstractWebSocketHandler {

    private static final long RECONNECT_BASE_MS = 1000;
    private static final long RECONNECT_MAX_MS = 30_000;
    private static final long REQUEST_TIMEOUT_SECONDS = 10;
    /**
     * 应用层心跳间隔与超时。
     *
     * <p>TCP keepalive 默认两小时，连接「假死」（对端进程挂住 / 中间设备丢状态）时
     * {@code session.isOpen()} 仍是 true，所有信令只会静默超时且永远不会触发重连。
     * 这里主动 ping，超时即关闭本地 session，交给 connectLoop 重连。</p>
     */
    private static final long HEARTBEAT_INTERVAL_MS = 20_000;
    private static final long HEARTBEAT_TIMEOUT_SECONDS = 8;

    private final RtcProperties rtcProperties;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicLong seq = new AtomicLong();
    private final ConcurrentHashMap<String, CompletableFuture<JsonNode>> pending = new ConcurrentHashMap<>();

    private String sfuUrl = "ws://127.0.0.1:3350";

    /**
     * 内部信令通道共享密钥，需与 sfu-server 的 SFU_INTERNAL_TOKEN 一致（值写在 Nacos 的 im.sfu.token）。
     * sfu-server 在握手阶段校验该密钥，缺失或错误会直接拒绝升级连接。
     */
    private String sfuToken = "";

    /** Node 主动事件回调：(roomId, username, type, data) */
    private volatile SfuEventConsumer eventConsumer;

    private volatile WebSocketSession session;
    private volatile boolean running = true;

    /** 单实例直连（兼容旧用法与单测；生产由 {@link SfuCluster} 按 URL 逐个创建） */
    public SfuInternalClient(RtcProperties rtcProperties) {
        this(rtcProperties, null, null);
    }

    public SfuInternalClient(RtcProperties rtcProperties, String sfuUrl, String sfuToken) {
        this.rtcProperties = rtcProperties;
        if (sfuUrl != null && !sfuUrl.isBlank()) this.sfuUrl = sfuUrl;
        if (sfuToken != null) this.sfuToken = sfuToken;
    }

    /** 当前通道是否可用；多实例路由据此摘除故障实例 */
    public boolean isConnected() {
        WebSocketSession current = session;
        return current != null && current.isOpen();
    }

    public String getUrl() {
        return sfuUrl;
    }

    /** 由 {@link SfuCluster} 在启动时调用（本类不再由 Spring 直接管理） */
    public void start() {
        if (rtcProperties.isTrtc()) {
            log.info("当前 RTC 模式为 trtc，跳过 SFU 内部通道：不建连、不重连");
            return;
        }
        Thread thread = new Thread(this::connectLoop, "sfu-internal-client-" + sfuUrl);
        thread.setDaemon(true);
        thread.start();

        Thread heartbeat = new Thread(this::heartbeatLoop, "sfu-internal-heartbeat-" + sfuUrl);
        heartbeat.setDaemon(true);
        heartbeat.start();
    }

    public void stop() {
        running = false;
        WebSocketSession current = session;
        session = null;
        synchronized (this) {
            notifyAll();
        }
        try {
            if (current != null && current.isOpen()) current.close();
        } catch (Exception ignored) {
        }
    }

    /**
     * 注册 Node 事件回调（业务层：LiveStreamHandler 收到后路由回对应浏览器 session）
     */
    public void setEventConsumer(SfuEventConsumer consumer) {
        this.eventConsumer = consumer;
    }

    /** 连接事件回调 */
    public void setConnectionListener(java.util.function.Consumer<Boolean> listener) {
        this.connectionListener = listener;
    }

    private volatile java.util.function.Consumer<Boolean> connectionListener;

    private void connectLoop() {
        // 双保险：即使将来有别处直接调用 connectLoop，也不会在 trtc 模式下发起连接
        if (rtcProperties.isTrtc()) return;

        long backoff = RECONNECT_BASE_MS;
        if (sfuToken == null || sfuToken.isEmpty()) {
            log.error("未配置 im.sfu.token，sfu-server 将拒绝内部通道连接，请检查 Nacos 的 im 配置");
        }
        String connectUrl = buildConnectUrl();
        while (running) {
            try {
                WebSocketSession newSession = new StandardWebSocketClient()
                        .execute(this, connectUrl)
                        .get(10, TimeUnit.SECONDS);
                synchronized (this) {
                    session = newSession;
                }
                backoff = RECONNECT_BASE_MS;
                java.util.function.Consumer<Boolean> listener = connectionListener;
                if (listener != null) listener.accept(true);
                log.info("SFU 内部通道已连接: {}", sfuUrl);

                // 等待连接断开（afterConnectionClosed 中唤醒）
                synchronized (this) {
                    while (running && session == newSession) {
                        this.wait();
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                log.warn("SFU 内部通道连接失败，{}ms 后重试: {}", backoff, e.getMessage());
                try {
                    Thread.sleep(backoff);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
                backoff = Math.min(backoff * 2, RECONNECT_MAX_MS);
            }
        }
    }

    /**
     * 应用层心跳：每 20s 发一次 admin ping，8s 内拿不到 pong 即判定通道不可用，
     * 主动关闭本地 session 交给 connectLoop 重连。
     *
     * <p>sfu-server 对 ping 直接回 { pong: true }，不触及任何媒体逻辑，代价可忽略。
     * 与 sfu-server 侧的 ws ping/pong 互为兜底：任何一端半开都能被发现。</p>
     */
    private void heartbeatLoop() {
        while (running) {
            try {
                Thread.sleep(HEARTBEAT_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (!running) return;
            WebSocketSession current = session;
            // 未连接时由 connectLoop 负责重连，心跳不参与
            if (current == null || !current.isOpen()) continue;
            try {
                sendAdmin("ping", null).get(HEARTBEAT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (Exception e) {
                log.warn("SFU 内部通道心跳失败，断开重连: {}", e.getMessage());
                closeQuietly(current);
            }
        }
    }

    private void closeQuietly(WebSocketSession target) {
        try {
            if (target != null && target.isOpen()) target.close();
        } catch (Exception ignored) {
        }
    }

    /** 拼接握手 URL，附带内部通道密钥（sfu-server 在 upgrade 阶段校验） */
    private String buildConnectUrl() {
        if (sfuToken == null || sfuToken.isEmpty()) {
            return sfuUrl;
        }
        String separator = sfuUrl.contains("?") ? "&" : "?";
        return sfuUrl + separator + "token="
                + java.net.URLEncoder.encode(sfuToken, java.nio.charset.StandardCharsets.UTF_8);
    }

    @Override
    protected void handleTextMessage(WebSocketSession wsSession, TextMessage message) throws Exception {
        JsonNode root = objectMapper.readTree(message.getPayload());

        // 请求响应：按内部 requestId 匹配
        String requestId = root.path("requestId").asText(null);
        if (requestId != null && !requestId.isEmpty()) {
            CompletableFuture<JsonNode> future = pending.remove(requestId);
            if (future != null) {
                if (root.path("ok").asBoolean(false)) {
                    future.complete(root.path("data"));
                } else {
                    future.completeExceptionally(new IllegalStateException(root.path("error").asText("未知 SFU 错误")));
                }
            }
            return;
        }

        // Node 主动事件
        if ("node".equals(root.path("event").asText())) {
            SfuEventConsumer consumer = eventConsumer;
            if (consumer != null) {
                consumer.accept(
                        root.path("roomId").asText(null),
                        root.path("username").asText(null),
                        root.path("type").asText(null),
                        root.path("data")
                );
            }
        }
    }

    @Override
    public void handleTransportError(WebSocketSession wsSession, Throwable exception) throws Exception {
        log.warn("SFU 内部通道传输错误: {}", exception.getMessage());
        // 连接断开逻辑由 afterConnectionClosed 统一处理（触发重连）
        if (wsSession != null && wsSession.isOpen()) {
            wsSession.close();
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession wsSession, org.springframework.web.socket.CloseStatus status) throws Exception {
        log.warn("SFU 内部通道断开: {}", status);
        // 通道已断，在途请求不会再有任何响应：立即以异常结束，避免调用方白等 10s 超时。
        // 心跳线程也因此立刻得到反馈并进入下一轮，不会卡在 get() 上。
        IllegalStateException closed = new IllegalStateException("SFU 内部通道已断开");
        pending.forEach((requestId, future) -> future.completeExceptionally(closed));
        pending.clear();
        synchronized (this) {
            if (session != null && session.equals(wsSession)) {
                session = null;
            }
            this.notifyAll(); // 唤醒 connectLoop 进入重连
        }
        java.util.function.Consumer<Boolean> listener = connectionListener;
        if (listener != null) listener.accept(false);
    }

    /**
     * 转发浏览器媒体信令到 sfu-server，返回其 data 内容（不带连接实例 id，按用户名归属资源）
     */
    public CompletableFuture<JsonNode> request(String roomId, String username, String type, Object payload) {
        return request(roomId, username, null, type, payload);
    }

    /**
     * 转发浏览器媒体信令到 sfu-server，返回其 data 内容
     *
     * @param clientId 浏览器连接实例 id（{@link WebSocketSession#getId()}）。同名用户可能在多个
     *                 标签页里同时进同一个直播间，sfu-server 用它区分媒体资源归属：
     *                 一个标签页退出时只释放自己的 transport，不会掐掉另一个标签页的流。
     *                 传 null 时 sfu-server 退化为按用户名归属（旧行为）。
     */
    public CompletableFuture<JsonNode> request(String roomId, String username, String clientId,
                                              String type, Object payload) {
        if (rtcProperties.isTrtc()) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("当前为 TRTC 模式，SFU 内部通道未启用"));
        }
        WebSocketSession current = session;
        if (current == null || !current.isOpen()) {
            return CompletableFuture.failedFuture(new IllegalStateException("SFU 内部通道未连接"));
        }
        String requestId = "srv-" + seq.incrementAndGet();

        Map<String, Object> envelope = new HashMap<>();
        // 明确标记为用户信令信封；管理类指令走独立的 admin 信封，二者在 sfu-server 侧分离处理
        envelope.put("channel", "user");
        envelope.put("requestId", requestId);
        envelope.put("sessionId", username);
        if (clientId != null && !clientId.isBlank()) envelope.put("clientId", clientId);
        envelope.put("roomId", roomId);
        envelope.put("type", type);
        envelope.put("payload", payload);

        CompletableFuture<JsonNode> future = new CompletableFuture<>();
        pending.put(requestId, future);
        // 任何结束方式（正常响应 / 异常 / orTimeout 超时）都要移除条目，避免 pending 长期泄漏
        future.whenComplete((result, error) -> pending.remove(requestId));
        try {
            synchronized (current) {
                current.sendMessage(new TextMessage(objectMapper.writeValueAsString(envelope)));
            }
        } catch (Exception e) {
            pending.remove(requestId);
            return CompletableFuture.failedFuture(e);
        }
        return future.orTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    /** 供单测断言 pending 清理情况，不对外暴露 */
    int pendingSize() {
        return pending.size();
    }

    /**
     * 通知 sfu-server 关闭整个房间的媒体链路（直播结束时调用，fire-and-forget）
     *
     * <p><b>安全边界</b>：这是管理类指令，只能由本方法以 admin 信封发出。
     * 浏览器信令走 {@link #request(String, String, String, Object)} 构造的 user 信封，
     * 且 LiveStreamHandler 对 sfu_* 类型做了白名单，因此 sfu_close_room 无法到达 sfu-server。
     * sfu-server 侧要求 channel=admin 且不带 sessionId，不要给此信封补 sessionId。</p>
     */
    public void closeRoom(String roomId) {
        if (rtcProperties.isTrtc()) return;
        // 有响应超时兜底并记录失败原因：sfu-server 侧另有空闲房间回收，
        // 单次通知丢失不会让房间永久泄漏，但失败必须可见
        sendAdmin("close_room", roomId).whenComplete((data, ex) -> {
            if (ex != null) {
                log.warn("通知 sfu-server 关闭房间 {} 失败: {}", roomId, ex.getMessage());
            }
        });
    }

    /**
     * 发送管理类信封（channel=admin，不带 sessionId），返回与 requestId 匹配的响应。
     * 管理信令只能由服务端构造，绝不能把浏览器 payload 拼进来。
     */
    private CompletableFuture<JsonNode> sendAdmin(String type, String roomId) {
        WebSocketSession current = session;
        if (current == null || !current.isOpen()) {
            return CompletableFuture.failedFuture(new IllegalStateException("SFU 内部通道未连接"));
        }
        String requestId = "srv-" + seq.incrementAndGet();
        Map<String, Object> envelope = new HashMap<>();
        envelope.put("channel", "admin");
        envelope.put("requestId", requestId);
        if (roomId != null) envelope.put("roomId", roomId);
        envelope.put("type", type);

        CompletableFuture<JsonNode> future = new CompletableFuture<>();
        pending.put(requestId, future);
        future.whenComplete((result, error) -> pending.remove(requestId));
        try {
            synchronized (current) {
                current.sendMessage(new TextMessage(objectMapper.writeValueAsString(envelope)));
            }
        } catch (Exception e) {
            pending.remove(requestId);
            return CompletableFuture.failedFuture(e);
        }
        return future.orTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * 通知 sfu-server 该用户离开房间并清理其媒体资源（fire-and-forget）
     */
    public void leaveRoom(String roomId, String username) {
        leaveRoom(roomId, username, null);
    }

    /**
     * 通知 sfu-server 释放某个连接实例的媒体资源。
     * 带 clientId 时只关该标签页自己的 transport——同一用户在其他标签页的直播不受影响。
     */
    public void leaveRoom(String roomId, String username, String clientId) {
        if (rtcProperties.isTrtc()) return;
        request(roomId, username, clientId, "leave_room", null)
                .exceptionally(ex -> {
                    log.debug("通知 sfu-server 用户 {} 离开房间 {} 失败: {}", username, roomId, ex.getMessage());
                    return null;
                });
    }
}