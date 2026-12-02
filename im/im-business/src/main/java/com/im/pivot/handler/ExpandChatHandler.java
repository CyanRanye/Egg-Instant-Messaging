package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.entity.User;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.ExpandMatchService;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.SensitiveWordService;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 扩列聊天 WebSocket 信令处理器。
 *
 * <p>用户身份直接使用 {@code AuthHandshakeInterceptor} 校验 JWT 后写入会话的账户号，
 * 不再生成临时匿名 ID：匹配成功时双方会收到对方的账户号、昵称与头像，
 * 聊天结束后可据此查看资料并申请添加好友。</p>
 *
 * <p>必须作为 Spring 单例 Bean 使用：跨节点消息处理器与扫描结果回调都在
 * {@link PostConstruct} 中注册，若手工 {@code new} 出来则注册不会执行。</p>
 *
 * <p>匹配池、排队队列、匹配关系全部由 {@link ExpandMatchService} 在 Redis 中维护，
 * 多节点通过账户号作为唯一键协作。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExpandChatHandler extends TextWebSocketHandler implements WsChannelMonitor {
    private static final String HANDLER_TYPE = "expand_chat";
    private static final String DEFAULT_AVATAR = "default_avatar.png";

    /** 前端轮询排队状态的控制帧 */
    private static final String QUEUE_STATUS_COMMAND = "__QUEUE_STATUS__";
    private static final String QUEUE_POSITION_PREFIX = "QUEUE_POSITION:";
    private static final String QUEUE_FULL = "QUEUE_FULL";
    private static final String POOL_ENTERED = "POOL_ENTERED";
    private static final String MATCH_TIMEOUT = "MATCH_TIMEOUT";
    private static final String PARTNER_INFO_PREFIX = "PARTNER_INFO:";
    /** 跨节点关闭指令：对方节点收到后先下发帧，再关闭连接 */
    private static final String CLOSE_PREFIX = "__CLOSE__:";

    private final ExpandMatchService matchService;
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    private final IpRegionService ipRegionService;
    private final SensitiveWordService sensitiveWordService;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;
    /** 本节点的扩列用户：账户号 -> session */
    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    /** 国内省级行政区（简称，含港澳台）；不在此集合内视为海外用户 */
    private static final Set<String> DOMESTIC_REGIONS = Set.of(
            "北京", "天津", "河北", "山西", "内蒙古", "辽宁", "吉林", "黑龙江",
            "上海", "江苏", "浙江", "安徽", "福建", "江西", "山东", "河南",
            "湖北", "湖南", "广东", "广西", "海南", "重庆", "四川", "贵州",
            "云南", "西藏", "陕西", "甘肃", "青海", "宁夏", "新疆",
            "中国台湾", "中国香港", "中国澳门");

    @PostConstruct
    public void registerCrossNodeHandler() {
        // 扫描结果（匹配成功 / 超时踢出）由匹配服务异步回调，跨节点用户通过 Redis 下发
        matchService.setScanResultConsumer(this::handleScanOutcome);
        redisMessageSubscriber.registerHandler(HANDLER_TYPE, (msg, raw) -> {
            String targetUser = msg.getTargetUser();
            String payload = msg.getMessagePayload();
            if (targetUser == null || payload == null) return;
            if (payload.startsWith(CLOSE_PREFIX)) {
                deliverAndClose(targetUser, payload.substring(CLOSE_PREFIX.length()));
                return;
            }
            // 只有持有该用户的节点才真正下发；其它节点忽略
            WebSocketSession session = sessions.get(targetUser);
            if (session != null && session.isOpen()) {
                sendLocal(session, payload);
            }
        });
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        SessionRegistry.get().register(channel(), session);
        String username = usernameOf(session);
        if (username == null || username.isBlank()) {
            // 正常情况下 AuthHandshakeInterceptor 已拦截；这里兜底，绝不降级为匿名用户
            log.warn("[扩列] 握手缺少已认证账户号，关闭连接: sessionId={}", session.getId());
            closeSession(session, "unauthorized");
            return;
        }

        // 同一账户重复建连时以新连接为准，旧连接静默关闭（其关闭回调会因不再是当前连接而跳过清理）
        WebSocketSession previous = sessions.put(username, session);
        if (previous != null && previous != session && previous.isOpen()) {
            closeSession(previous, "replaced");
        }
        matchService.trackLocal(username);

        User user = userRepository.findByUsername(username).orElse(null);
        String nickname = user == null ? username : user.getDisplayName();
        String avatar = user == null || user.getAvatar() == null || user.getAvatar().isBlank()
                ? DEFAULT_AVATAR : user.getAvatar();

        // 解析用户属地与地区匹配期望（?expectRegion=广东，URL 编码）
        String region = ipRegionService.getByIp((String) session.getAttributes().get("ip"));
        String expectRegion = extractExpectRegion(session);
        // 海外用户（属地不在国内省级集合）只能随机匹配，忽略定向期望
        if (expectRegion != null && !expectRegion.isBlank() && !DOMESTIC_REGIONS.contains(region)) {
            log.info("[扩列] 海外用户({}) 忽略定向期望: {}", region, expectRegion);
            expectRegion = null;
        }

        // 断线重连时若已有匹配关系，直接恢复匹配界面，避免把已匹配用户重新塞回队列
        if (matchService.getPair(username) != null) {
            sendStatus(username, new ExpandMatchService.QueueStatus(
                    ExpandMatchService.QueueState.MATCHED, 0));
            return;
        }

        // 新用户先进入排队队列，再由队列按 FIFO 补入匹配池
        ExpandMatchService.EnqueueResult result =
                matchService.enqueueAndStatus(username, nickname, avatar, region, expectRegion);
        if (result.queueFull()) {
            sendMessage(username, QUEUE_FULL);
            closeSession(session, "queue_full");
            return;
        }
        sendStatus(username, result.status());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String username = usernameOf(session);
        if (username == null) return;
        String payload = message.getPayload();

        // 排队状态轮询：前端每 6 秒发一次，避免全量推送位置变化
        if (QUEUE_STATUS_COMMAND.equals(payload)) {
            ExpandMatchService.QueueStatus status = matchService.queueStatus(username);
            if (status == null) {
                // Redis 抖动：保持当前状态，下一次轮询再判断，避免误踢用户
                return;
            }
            if (status.state() == ExpandMatchService.QueueState.ABSENT) {
                closeWithTimeout(username);
            } else {
                sendStatus(username, status);
            }
            return;
        }

        String matchedUser = matchService.getMatchedUser(username);
        if (matchedUser != null) {
            // 敏感词过滤后再转发给对方（对方可能在其它节点）
            String content = payload == null ? "" : sensitiveWordService.filter(payload);
            sendMessage(matchedUser, "MESSAGE:" + content);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        SessionRegistry.get().unregister(channel(), session);
        String username = usernameOf(session);
        if (username == null) return;
        // 已被同账户的新连接替换：不要清掉新连接的匹配状态
        if (!sessions.remove(username, session)) return;

        matchService.untrackLocal(username);
        matchService.removeAlive(username);

        // 已匹配：清理关系并通知对方；未匹配：退池/退队并触发补位扫描
        String matchedUser = matchService.getMatchedUser(username);
        if (matchedUser != null) {
            matchService.disconnectUser(username);
            sendMessage(matchedUser, "PARTNER_DISCONNECTED");
        } else {
            matchService.leaveAndMaintain(username);
        }
    }

    /**
     * 根据当前状态下发对应帧。
     */
    private void sendStatus(String username, ExpandMatchService.QueueStatus status) {
        if (status == null) {
            return;
        }
        switch (status.state()) {
            case QUEUED -> sendMessage(username, QUEUE_POSITION_PREFIX + status.ahead());
            case POOL -> sendMessage(username, POOL_ENTERED);
            case MATCHED -> {
                ExpandMatchService.PairEntry pair = matchService.getPair(username);
                if (pair != null) {
                    sendMatchInfo(username, pair.partnerId(), pair.partnerNickname(),
                            pair.partnerAvatar(), pair.region());
                } else {
                    sendMessage(username, "MATCHED");
                }
            }
            default -> {
                // ABSENT 由轮询分支关闭连接，这里不主动处理
            }
        }
    }

    /**
     * 处理匹配服务的异步扫描结果。
     */
    private void handleScanOutcome(ExpandMatchService.ScanOutcome outcome) {
        for (ExpandMatchService.ScanPair pair : outcome.pairs()) {
            // 双方互相拿到对方的账户号、昵称、头像与属地
            sendMatchInfo(pair.aId(), pair.bId(), pair.bNickname(), pair.bAvatar(), pair.bRegion());
            sendMatchInfo(pair.bId(), pair.aId(), pair.aNickname(), pair.aAvatar(), pair.aRegion());
        }
        for (String expiredUser : outcome.expired()) {
            closeWithTimeout(expiredUser);
        }
    }

    /**
     * 下发对方资料帧（JSON）与 MATCHED 帧。
     */
    private void sendMatchInfo(String username, String partnerUsername, String partnerNickname,
                               String partnerAvatar, String partnerRegion) {
        try {
            String info = objectMapper.writeValueAsString(new PartnerInfo(
                    partnerUsername,
                    partnerNickname == null || partnerNickname.isBlank() ? partnerUsername : partnerNickname,
                    partnerAvatar == null || partnerAvatar.isBlank() ? DEFAULT_AVATAR : partnerAvatar,
                    partnerRegion == null ? "" : partnerRegion));
            sendMessage(username, PARTNER_INFO_PREFIX + info);
        } catch (Exception e) {
            log.warn("[扩列] 组装对方资料失败: username={}, partner={}, error={}",
                    username, partnerUsername, e.getMessage());
        }
        sendMessage(username, "MATCHED");
    }

    /**
     * 池内超时：提示后关闭连接；不在本节点的用户经 Redis 通知其所在节点关闭。
     */
    private void closeWithTimeout(String username) {
        WebSocketSession session = sessions.get(username);
        if (session != null) {
            sendMessage(username, MATCH_TIMEOUT);
            closeSession(session, "match_timeout");
            return;
        }
        // 不在本节点：经 Redis 通知持有连接的节点（异步投递，不阻塞扫描/WS 线程）
        redisMessagePublisher.publishToUserAsync(HANDLER_TYPE, username, CLOSE_PREFIX + MATCH_TIMEOUT);
    }

    /**
     * 本节点收到跨节点关闭指令后：下发最后一帧并关闭连接。
     */
    private void deliverAndClose(String username, String frame) {
        WebSocketSession session = sessions.get(username);
        if (session == null) {
            return;
        }
        sendLocal(session, frame);
        closeSession(session, "match_timeout");
    }

    /**
     * 向用户发送一帧：本节点在线则直接下发，否则经 Redis 投递给持有该连接的节点。
     */
    private void sendMessage(String username, String message) {
        WebSocketSession session = sessions.get(username);
        if (session != null) {
            if (session.isOpen()) {
                sendLocal(session, message);
            }
            return;
        }
        /**
         * 跨节点投递走异步：同步 convertAndSend 会让 WS 线程等一次 Redis RTT，
         * 匹配风暴时整条连接的处理都会被拖慢；异常由发布器内部记录，不影响匹配主流程
         */
        redisMessagePublisher.publishToUserAsync(HANDLER_TYPE, username, message);
    }

    /**
     * 仅本节点下发，不转发，避免 Redis 消息回环。
     */
    private void sendLocal(WebSocketSession session, String message) {
        try {
            synchronized (session) {
                if (session.isOpen()) {
                    session.sendMessage(new TextMessage(message));
                }
            }
        } catch (Exception e) {
            log.warn("[扩列] 本节点的消息下发失败: sessionId={}, error={}",
                    session.getId(), e.getMessage());
        }
    }

    /**
     * 关闭连接（先发完最后一帧再关）。
     */
    private void closeSession(WebSocketSession session, String reason) {
        try {
            synchronized (session) {
                if (session.isOpen()) {
                    session.close(CloseStatus.NORMAL.withReason(reason));
                }
            }
        } catch (Exception e) {
            log.debug("[扩列] 关闭连接失败: sessionId={}, error={}", session.getId(), e.getMessage());
        }
    }

    /** 从 session attributes 取已认证账户号 */
    private String usernameOf(WebSocketSession session) {
        Object value = session.getAttributes().get("username");
        return value == null ? null : value.toString();
    }

    /** 从握手 URL query 中解析 expectRegion（URL 解码）；未携带返回 null */
    private String extractExpectRegion(WebSocketSession session) {
        try {
            URI uri = session.getUri();
            if (uri == null) return null;
            String query = uri.getQuery();
            if (query == null) return null;
            for (String pair : query.split("&")) {
                int idx = pair.indexOf('=');
                if (idx <= 0) continue;
                String key = pair.substring(0, idx);
                if ("expectRegion".equals(key)) {
                    return URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                }
            }
        } catch (Exception e) {
            log.warn("[扩列] 解析 expectRegion 失败: {}", e.getMessage());
        }
        return null;
    }

    @Override
    public String channel() {
        return "/wss/expand-chat";
    }

    /** 对方资料帧的内容 */
    private record PartnerInfo(String username, String nickname, String avatar, String region) {
    }
}
