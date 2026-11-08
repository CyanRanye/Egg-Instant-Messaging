package com.im.pivot.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.RtcConfigService;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 远程控屏 WebSocket 信令处理器
 *
 * <p>负责好友间远程控制连接的建立、控制配对与输入事件转发。媒体面有两种形态，
 * 由 {@code im.rtc.mode} 在服务端决定并随配对消息下发给双方，保证两端一致：</p>
 * <ul>
 *   <li><b>native（内网生产）</b>：原 WebRTC P2P + DataChannel，ICE 服务器由服务端下发，
 *       不需要公网 STUN，也不加载任何云 SDK；</li>
 *   <li><b>trtc（公网生产）</b>：屏幕视频走 TRTC 房间中转，只使用进房/推拉流等基础能力，
 *       不使用云端录制、混流、旁路直播、自定义消息/SEI 等增值功能。
 *       键鼠输入始终走本信令通道，不经过 TRTC。</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RemoteControlHandler extends TextWebSocketHandler implements WsChannelMonitor {
    private final ObjectMapper objectMapper = new ObjectMapper();
    // 所有在线用户的 WebSocket 会话
    private static final Map<String, WebSocketSession> userSessions = new ConcurrentHashMap<>();
    // 控制配对关系: controller <-> target
    private static final Map<String, String> controlPairs = new ConcurrentHashMap<>();
    // 记录谁在控制谁: controller -> target
    private static final Map<String, String> controllerToTarget = new ConcurrentHashMap<>();
    // 记录被谁控制: target -> controller
    private static final Map<String, String> targetToController = new ConcurrentHashMap<>();
    /**
     * 跨节点配对关系：rc:pair:{username} -> 对端用户名。
     * 本地 Map 只覆盖“本节点处理的请求/响应”，多节点部署时另一端可能落在别的节点，
     * 因此配对关系必须写进 Redis，否则 control_end / 连接关闭时找不到对端、无法通知。
     */
    private static final String PAIR_KEY_PREFIX = "rc:pair:";
    private static final Duration PAIR_TTL = Duration.ofHours(2);
    /**
     * 一次控制会话的服务端凭据：rc:session:{sessionId} -> "controller|target"。
     * sessionId 只由服务端生成，用于 TRTC 房间号映射与输入注入校验；
     * 跨节点部署时控制端与被控端可能落在不同节点，所以必须写 Redis。
     */
    private static final String SESSION_KEY_PREFIX = "rc:session:";
    private static final Duration SESSION_TTL = Duration.ofHours(2);
    /** sessionId -> "controller|target" 的本节点缓存，避免高频输入事件反复读 Redis */
    private static final Map<String, String> localSessions = new ConcurrentHashMap<>();
    /** 单条控制指令的 WS 帧上限，防止畸形大包占满 8KB 缓冲区 */
    private static final int MAX_INPUT_FRAME_BYTES = 4096;
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    private final RedisTemplate<String, Object> redisTemplate;
    private final NicknameService nicknameService;
    private final RtcConfigService rtcConfigService;
    private final WorldFanoutEngine fanoutEngine;

    /** 每连接一个扇出频道：订阅线程只入队，真正写 socket 交给扇出 worker */
    private static String sessionChannel(String username) {
        return "rc:" + username;
    }

    @PostConstruct
    public void registerCrossNodeHandler() {
        redisMessageSubscriber.registerHandler("remote_control", (msg, raw) -> {
            String targetUser = msg.getTargetUser();
            String payload = msg.getMessagePayload();
            if (targetUser == null || payload == null) return;
            WebSocketSession session = userSessions.get(targetUser);
            if (session == null || !session.isOpen()) return;
            // 只在订阅线程入队，不在 Redis 订阅线程里直接写 socket
            fanoutEngine.sendTo(session, new TextMessage(payload));
        });
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        SessionRegistry.get().register(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username != null) {
            userSessions.put(username, session);
            fanoutEngine.register(session, sessionChannel(username));
            log.info("远程控屏连接建立: {}", username);
        }
    }

    @Override
    public String channel() {
        return "/wss/remote-control";
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String username = (String) session.getAttributes().get("username");
        if (username == null) return;

        String payload = message.getPayload();

        // 应用层保活帧：前端 wsHeartbeat 用纯文本 __ping__ 保活（Tomcat 10 分钟空闲超时），
        // 不走 JSON 解析，避免每 8 分钟刷一条 “处理远程控屏消息错误”
        if ("__ping__".equals(payload)) {
            if (session.isOpen()) {
                // 统一走扇出队列，避免 WS 线程直接写 socket
                fanoutEngine.sendTo(session, new TextMessage("{\"type\":\"pong\"}"));
            }
            return;
        }

        try {
            JsonNode json = objectMapper.readTree(payload);
            String type = json.get("type").asText();

            switch (type) {
                case "control_request":
                    handleControlRequest(username, json);
                    break;
                case "control_response":
                    handleControlResponse(username, json);
                    break;
                case "control_end":
                    handleControlEnd(username, json);
                    break;
                case "control_input":
                    // TRTC 形态下的键鼠输入：严格校验配对方向后转发给被控端
                    handleControlInput(username, json);
                    break;
                case "offer":
                case "answer":
                case "ice_candidate":
                case "request_offer":
                    forwardMessage(username, json);
                    break;
                case "keepalive":
                    // 心跳，不做处理
                    break;
                default:
                    log.error("未知的远程控屏消息类型: {}", type);
            }
        } catch (Exception e) {
            log.error("处理远程控屏消息错误: {}", e.getMessage(), e);
        }
    }

    /**
     * 处理控制请求
     * 控制端 -> 服务器 -> 被控端
     */
    private void handleControlRequest(String controller, JsonNode json) throws IOException {
        String target = json.get("target").asText();

        // 检查被控端是否在线
        if (!userSessions.containsKey(target)) {
            sendMessage(controller, createMsg("control_error", null)
                    .put("reason", "对方未连接服务器"));
            return;
        }

        // 检查被控端是否正在被其他人控制（本地优先，跨节点查 Redis 配对）
        String currentController = targetToController.get(target);
        if (currentController == null) currentController = peerOf(target);
        if (currentController != null) {
            sendMessage(controller, createMsg("control_error", null)
                    .put("reason", "对方正在被 " + currentController + " 控制"));
            return;
        }

        // 检查自己是否正在控制别人
        if (controllerToTarget.containsKey(controller)) {
            sendMessage(controller, createMsg("control_error", null)
                    .put("reason", "你正在控制其他人，请先结束当前控制"));
            return;
        }

        // 会话标识只由服务端生成：它既是 TRTC 数字房间号的映射键，也是输入注入的校验凭据，
        // 客户端不能自己指定（否则可以伪造 accepted 或挤进别人的控制会话）
        String sessionId = newSession(controller, target);

        // 转发控制请求给被控端
        ObjectNode requestMsg = createMsg("control_request", controller);
        requestMsg.put("from", controller);
        requestMsg.put("sessionId", sessionId);
        sendMessage(target, requestMsg);
    }

    /**
     * 处理控制响应
     * 被控端 -> 服务器 -> 控制端 + 被控端
     *
     * <p>配对成功后由服务端统一决定媒体形态并把参数分别下发给两端：
     * 两端拿到的 mode 一定相同；trtc 形态下 userSig 按各自 userId 签发，
     * roomId 由同一个 sessionId 映射，因此必然进同一个房间。</p>
     */
    private void handleControlResponse(String target, JsonNode json) throws IOException {
        boolean accepted = json.get("accepted").asBoolean();
        String controller = json.get("target").asText();
        String sessionId = json.has("sessionId") ? json.get("sessionId").asText() : null;

        // 会话必须是服务端签发的，且 controller/target 与签发时完全一致。
        // 否则任意在线用户都能伪造 accepted 让控制端进入"已被接受"的状态。
        // 旧版前端不带 sessionId 时回落到原有行为（纯 native P2P），保证平滑升级。
        String owner = sessionOwner(sessionId);
        boolean validSession = owner != null && owner.equals(controller + "|" + target);
        if (sessionId != null && !validSession) {
            log.warn("[rc] 忽略无效的 control_response, session={}, controller={}, target={}",
                    sessionId, controller, target);
            sendMessage(controller, createMsg("control_error", null).put("reason", "控制会话已失效，请重新发起"));
            return;
        }

        if (!accepted) {
            if (sessionId != null) forgetSession(sessionId);
            sendMessage(controller, createMsg("control_rejected", target));
            return;
        }

        // 建立控制配对
        controlPairs.put(controller, target);
        controlPairs.put(target, controller);
        controllerToTarget.put(controller, target);
        targetToController.put(target, controller);
        // 配对关系写入 Redis，让另一个节点也能在 control_end / 连接关闭时找到对端
        rememberPair(controller, target);

        // 媒体形态：仅当服务端配置为 trtc 且两端凭证都签发成功才走 TRTC；
        // 配置缺失/异常一律回落内网 P2P，绝不因为云凭证问题让远程控屏不可用。
        String mediaMode = "native";
        Map<String, Object> controllerCfg = null;
        Map<String, Object> hostCfg = null;
        if (validSession) {
            try {
                controllerCfg = rtcConfigService.config("remote", sessionId, null, controller);
                hostCfg = rtcConfigService.config("remote", sessionId, null, target);
                if ("trtc".equals(controllerCfg.get("mode")) && "trtc".equals(hostCfg.get("mode"))) {
                    mediaMode = "trtc";
                }
            } catch (Exception e) {
                log.warn("[rc] RTC 配置下发失败，回落内网 P2P: {}", e.getMessage());
            }
        }

        boolean trtc = "trtc".equals(mediaMode);
        ObjectNode acceptedMsg = createMsg("control_accepted", target);
        ObjectNode startMsg = createMsg("control_start", controller);
        if (sessionId != null) {
            acceptedMsg.put("sessionId", sessionId);
            startMsg.put("sessionId", sessionId);
        }
        acceptedMsg.put("mediaMode", mediaMode);
        startMsg.put("mediaMode", mediaMode);
        // TRTC 形态没有 offer/answer，屏幕尺寸改为在配对时带给控制端做坐标映射
        if (json.has("screenWidth")) acceptedMsg.put("screenWidth", json.get("screenWidth").asInt());
        if (json.has("screenHeight")) acceptedMsg.put("screenHeight", json.get("screenHeight").asInt());
        if (trtc) {
            acceptedMsg.set("rtcConfig", objectMapper.valueToTree(controllerCfg));
            startMsg.set("rtcConfig", objectMapper.valueToTree(hostCfg));
        } else {
            // 内网生产：ICE 服务器由 Nacos 下发，未配置即空数组（只用 host candidate 直连）
            acceptedMsg.set("iceServers", iceServersNode(controllerCfg));
            startMsg.set("iceServers", iceServersNode(hostCfg));
        }

        // 先通知控制端，再通知被控端；两端都在收到消息之后才开始建媒体链路
        sendMessage(controller, acceptedMsg);
        sendMessage(target, startMsg);
    }

    /**
     * 处理控制结束
     */
    private void handleControlEnd(String username, JsonNode json) throws IOException {
        String reason = json.has("reason") ? json.get("reason").asText() : "";
        String sessionId = json.has("sessionId") ? json.get("sessionId").asText() : null;
        // 会话凭据先失效，避免结束后还有迟到的控制指令被当作有效输入转发
        if (sessionId != null) forgetSession(sessionId);
        forgetSessionsOf(username);

        // 本地 Map 优先，跨节点回落到 Redis 配对；两者都没有才认为没有会话
        String peer = peerOf(username);
        if (peer == null) return;

        ObjectNode msg = createMsg("control_end", username);
        if (!reason.isEmpty()) {
            msg.put("reason", reason);
        }
        if (sessionId != null) msg.put("sessionId", sessionId);
        sendMessage(peer, msg);
        cleanupPair(username, peer);
    }

    /**
     * 转发 WebRTC 信令到目标用户
     */
    private void forwardMessage(String sender, JsonNode json) throws IOException {
        String target = json.get("target").asText();
        String type = json.get("type").asText();

        ObjectNode forwardMsg = createMsg(type, sender);
        if (json.has("sdp")) {
            forwardMsg.put("sdp", json.get("sdp").asText());
        }
        if (json.has("candidate")) {
            forwardMsg.set("candidate", json.get("candidate"));
        }
        if (json.has("screenWidth")) {
            forwardMsg.put("screenWidth", json.get("screenWidth").asInt());
        }
        if (json.has("screenHeight")) {
            forwardMsg.put("screenHeight", json.get("screenHeight").asInt());
        }
        String forwardJson = forwardMsg.toString();

        // 本地转发：只入队，不在 WS 线程直接写 socket
        WebSocketSession targetSession = userSessions.get(target);
        if (targetSession != null && targetSession.isOpen()) {
            fanoutEngine.sendTo(targetSession, new TextMessage(forwardJson));
        }
        // 跨节点转发：异步发布，不阻塞信号处理线程
        redisMessagePublisher.publishToUserAsync("remote_control", target, forwardJson);
    }

    /**
     * 清理配对关系（本地 Map + Redis）
     */
    private void cleanupPair(String user1, String user2) {
        controlPairs.remove(user1);
        controlPairs.remove(user2);
        controllerToTarget.remove(user1);
        controllerToTarget.remove(user2);
        targetToController.remove(user1);
        targetToController.remove(user2);
        forgetPair(user1, user2);
    }

    /** 把配对关系写入 Redis（双向），供其他节点查询 */
    private void rememberPair(String user1, String user2) {
        try {
            redisTemplate.opsForValue().set(PAIR_KEY_PREFIX + user1, user2, PAIR_TTL);
            redisTemplate.opsForValue().set(PAIR_KEY_PREFIX + user2, user1, PAIR_TTL);
        } catch (Exception e) {
            log.warn("远程控屏配对写入 Redis 失败: {}", e.getMessage());
        }
    }

    /** 查询某用户的对端：本地 Map 优先，跨节点回落到 Redis */
    private String peerOf(String username) {
        if (username == null) return null;
        String peer = controllerToTarget.get(username);
        if (peer == null) peer = targetToController.get(username);
        if (peer != null) return peer;
        try {
            Object value = redisTemplate.opsForValue().get(PAIR_KEY_PREFIX + username);
            return value == null ? null : value.toString();
        } catch (Exception e) {
            log.warn("远程控屏配对读取 Redis 失败: {}", e.getMessage());
            return null;
        }
    }

    /** 删除 Redis 中的双向配对关系 */
    private void forgetPair(String user1, String user2) {
        try {
            redisTemplate.delete(PAIR_KEY_PREFIX + user1);
            redisTemplate.delete(PAIR_KEY_PREFIX + user2);
        } catch (Exception e) {
            log.warn("远程控屏配对清理 Redis 失败: {}", e.getMessage());
        }
    }

    /** 生成一次控制会话的服务端凭据，写本地缓存 + Redis（供跨节点校验） */
    private String newSession(String controller, String target) {
        String sessionId = UUID.randomUUID().toString().replace("-", "");
        String owner = controller + "|" + target;
        localSessions.put(sessionId, owner);
        try {
            redisTemplate.opsForValue().set(SESSION_KEY_PREFIX + sessionId, owner, SESSION_TTL);
        } catch (Exception e) {
            log.warn("远程控屏会话写入 Redis 失败: {}", e.getMessage());
        }
        return sessionId;
    }

    /** 查询会话归属 "controller|target"；本节点缓存优先，跨节点回落到 Redis */
    private String sessionOwner(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return null;
        String local = localSessions.get(sessionId);
        if (local != null) return local;
        try {
            Object value = redisTemplate.opsForValue().get(SESSION_KEY_PREFIX + sessionId);
            if (value == null) return null;
            String owner = value.toString();
            localSessions.put(sessionId, owner);
            return owner;
        } catch (Exception e) {
            log.warn("远程控屏会话读取 Redis 失败: {}", e.getMessage());
            return null;
        }
    }

    /** 让会话凭据失效 */
    private void forgetSession(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return;
        localSessions.remove(sessionId);
        try {
            redisTemplate.delete(SESSION_KEY_PREFIX + sessionId);
        } catch (Exception e) {
            log.warn("远程控屏会话清理 Redis 失败: {}", e.getMessage());
        }
    }

    /** 连接关闭等无法带上 sessionId 的场景：按用户名清理本节点已知的所有会话 */
    private void forgetSessionsOf(String username) {
        if (username == null) return;
        localSessions.forEach((sessionId, owner) -> {
            if (owner.startsWith(username + "|") || owner.endsWith("|" + username)) {
                forgetSession(sessionId);
            }
        });
    }

    /** native 形态下发 ICE 服务器；未配置时给空数组，前端不再硬编码公网 STUN */
    private JsonNode iceServersNode(Map<String, Object> cfg) {
        Object servers = cfg == null ? null : cfg.get("iceServers");
        return servers == null ? objectMapper.createArrayNode() : objectMapper.valueToTree(servers);
    }

    /**
     * 转发 TRTC 形态下的键鼠输入。
     *
     * <p>这是三条校验都不能少的高风险通道：一旦放行任意用户，等于允许远程操作他人电脑。</p>
     * <ol>
     *   <li>目标必须是当前配对的对端（本地 Map / Redis 双向索引）；</li>
     *   <li>sessionId 必须是服务端签发且未过期的会话；</li>
     *   <li>发送方必须是该会话的 controller，被控端不能反向注入。</li>
     * </ol>
     *
     * <p>不使用 createMsg（它会查昵称）：鼠标移动是高频消息，帧里只带最小字段。</p>
     */
    private void handleControlInput(String sender, JsonNode json) {
        if (!json.has("target") || !json.has("sessionId") || !json.has("input")) return;
        String target = json.get("target").asText();
        String sessionId = json.get("sessionId").asText();
        JsonNode input = json.get("input");
        if (!input.isObject()) return;

        String peer = peerOf(sender);
        if (peer == null || !peer.equals(target)) return;

        String owner = sessionOwner(sessionId);
        if (owner == null) return;
        String[] parts = owner.split("\\|", 2);
        if (parts.length != 2 || !parts[0].equals(sender) || !parts[1].equals(target)) return;

        ObjectNode out = objectMapper.createObjectNode();
        out.put("type", "control_input");
        out.put("from", sender);
        out.put("sessionId", sessionId);
        out.set("input", input);
        String payload = out.toString();
        if (payload.length() > MAX_INPUT_FRAME_BYTES) return;

        WebSocketSession targetSession = userSessions.get(target);
        if (targetSession != null && targetSession.isOpen()) {
            // 键鼠输入高频，同样只入队，避免慢客户端拖住 WS 处理线程
            fanoutEngine.sendTo(targetSession, new TextMessage(payload));
        }
        // 被控端可能在另一个业务节点：异步发布
        redisMessagePublisher.publishToUserAsync("remote_control", target, payload);
    }

    private ObjectNode createMsg(String type, String from) {
        ObjectNode msg = objectMapper.createObjectNode();
        msg.put("type", type);
        if (from != null) {
            msg.put("from", from);
            msg.put("fromNickname", nicknameService.of(from));
        }
        return msg;
    }

    private void sendMessage(String username, ObjectNode msg) throws IOException {
        // 本地发送：走扇出队列，WS 线程不再直接写 socket
        WebSocketSession session = userSessions.get(username);
        if (session != null && session.isOpen()) {
            fanoutEngine.sendTo(session, new TextMessage(msg.toString()));
        }
        // 跨节点转发：异步发布
        redisMessagePublisher.publishToUserAsync("remote_control", username, msg.toString());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws IOException {
        SessionRegistry.get().unregister(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username == null) return;

        userSessions.remove(username);
        fanoutEngine.unregister(session.getId(), sessionChannel(username));
        // 会话凭据也要失效，否则该用户重连后仍可能拿到旧 sessionId 发输入
        forgetSessionsOf(username);

        // 清理控制关系：本地 Map 优先，跨节点回落到 Redis 配对
        String peer = peerOf(username);
        if (peer != null) {
            sendMessage(peer, createMsg("control_end", username).put("reason", "对方已断开连接"));
            cleanupPair(username, peer);
        }

        log.info("远程控屏连接关闭: {}", username);
    }
}