package com.im.pivot.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.client.SfuInternalClient;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.entity.User;
import com.im.pivot.fanout.ChatBatcher;
import com.im.pivot.fanout.DanmakuBatcher;
import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.model.LiveStreamMessage;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.LiveViewerCounter;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.SensitiveWordService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 直播 WebSocket 信令处理器
 * 负责直播的聊天、消息转发、断开连接等
 *
 * <p><b>跨节点模型（2026-11）</b>：
 * <ul>
 *   <li>房间元数据以 Redis {@code live:room:{roomId}} 为权威，含 {@code hostNode} 归属；</li>
 *   <li>观众可以落在任意业务节点：加入房间只校验 Redis 元数据，不再依赖本节点是否托管主播；</li>
 *   <li>弹幕帧经 {@code live_danmaku} 频道跨节点广播，各节点只扇出给本节点观众；</li>
 *   <li>观众数由 {@link LiveViewerCounter} 按节点计数后汇总，单节点崩溃由 TTL 自动回收；</li>
 *   <li>观众进出通知主播时若主播不在本节点，经 {@code live_event} 定向投递到持有该主播连接的节点。</li>
 * </ul>
 *
 * <p><b>双通道模型</b>：一条用户发言拆成两路互不影响的投递。
 * <ul>
 *   <li>{@code live:{roomId}:chat} —— 直播间消息（聊天列表），高保留率：
 *       每个窗口有较高条数预算，超出预算时按比例采样（主播消息豁免），
 *       房间内所有人（含主播）都订阅；</li>
 *   <li>{@code live:{roomId}:danmaku} —— 飘屏弹幕，低预算随机采样，
 *       只有开启了弹幕的观众订阅；主播永不订阅。</li>
 * </ul>
 * 「关闭弹幕」= 退订弹幕频道，服务端不再为该连接投递，不是前端隐藏。</p>
 *
 * <p><b>弹幕洪峰</b>：{@code chat_message} 不再逐条扇出，两路各交给一个合批器
 * 做房间级随机采样 + 50ms 合批，扇出次数从「消息条数」降到「帧数」。
 * 发送者通过 {@code chat_ack} 确认受理，自己的消息靠前端乐观渲染保证必见。</p>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class LiveStreamHandler extends TextWebSocketHandler implements WsChannelMonitor {
    private static final ObjectMapper STATIC_MAPPER = new ObjectMapper();

    /**
     * 允许浏览器透传给 sfu-server 的信令类型白名单。
     * close_room 等管理类指令会销毁整个房间，只能由服务端内部通道（admin 信封）发起，
     * 绝不在此开放；新增 SFU 信令时必须先评估权限并在此登记。
     */
    private static final Set<String> ALLOWED_SFU_TYPES = Set.of(
            "get_router_rtp_capabilities",
            "create_webrtc_transport",
            "connect_transport",
            "produce",
            "consume",
            "resume",
            "set_preferred_layers",
            "close_producer",
            "get_producers",
            "leave_room"
    );
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    private final StringRedisTemplate stringRedisTemplate;
    private final SfuInternalClient sfuInternalClient;
    @Qualifier("liveFanoutEngine")
    private final WorldFanoutEngine fanoutEngine;
    private final DanmakuBatcher danmakuBatcher;
    private final ChatBatcher chatBatcher;
    private final LiveViewerCounter viewerCounter;
    private final SensitiveWordService sensitiveWordService;
    private final NicknameService nicknameService;
    private final NodeIdentity nodeIdentity;
    private final UserRepository userRepository;

    /**
     * 直播间消息频道：房间内所有人（含主播）都订阅，高保留率、不随机丢弃。
     * 频道名保持 {@code live:} 前缀，扇出引擎据此使用较小的出站队列容量。
     */
    private static String chatChannel(String roomId) {
        return "live:" + roomId + ":chat";
    }

    /**
     * 弹幕频道：只有「开启了弹幕」的观众订阅，主播永不订阅。
     * 关闭弹幕 = 退订该频道，服务端因此不再为这条连接投递任何弹幕帧（非前端隐藏）。
     */
    private static String danmakuChannel(String roomId) {
        return "live:" + roomId + ":danmaku";
    }

    /** 连接级弹幕偏好属性：断线重连后由前端 join_room 带回 */
    private static final String DANMAKU_ATTR = "liveDanmakuEnabled";

    /** 房间元数据 Redis Key 前缀：live:room:{roomId} */
    private static final String ROOM_KEY_PREFIX = "live:room:";

    /**
     * 房间索引（ZSET，score=createdAt，member=roomId）：
     * 列表接口用 ZRANGE 取房间号，替代 SCAN 全库遍历，复杂度与房间总数解耦。
     */
    private static final String ROOM_INDEX_KEY = "live:rooms";

    /**
     * 房间元数据 TTL（秒）。需远大于前端心跳间隔（典型 10~30s），
     * 由主播心跳续期；主播断线不续期则超时兜底清理，防止脏房间残留。
     */
    private static final long ROOM_TTL_SECONDS = 600L;

    /**
     * 断线后的延迟清理调度器：全类共享单条 daemon 线程，
     * 避免每条主播断线都 new Timer() 导致线程爆炸。
     */
    private static final ScheduledExecutorService ROOM_CLEANER =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "live-room-cleaner");
                t.setDaemon(true);
                return t;
            });

    /**
     * 房间 TTL 续期调度器。独立于 ROOM_CLEANER，避免 Redis 调用阻塞断线清理。
     */
    private static final ScheduledExecutorService ROOM_TTL_RENEWER =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "live-room-ttl-renewer");
                t.setDaemon(true);
                return t;
            });

    /**
     * 观众数广播调度器：把「每次进房/退房都广播一次」的 O(N²) 惊群
     * 收敛成每秒一次汇总推送 —— 1000 人陆续进房从 100 万帧降到 1 帧/秒。
     */
    private static final ScheduledExecutorService VIEWER_COUNT_TICKER =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "live-viewer-count");
                t.setDaemon(true);
                return t;
            });

    /**
     * 房间 TTL 续期间隔（秒）。需明显小于 ROOM_TTL_SECONDS，给 Redis 抖动和调度延迟留余量。
     */
    private static final long ROOM_RENEW_INTERVAL_SECONDS = 60L;

    /** 观众数广播节拍（秒） */
    private static final long VIEWER_COUNT_INTERVAL_SECONDS = 1L;

    /** 单用户弹幕发送上限（条/秒），防止单人刷屏吃掉整个房间的采样预算 */
    private static final int USER_MSG_PER_SECOND = 10;

    private static final String USER_WINDOW_ATTR = "liveDanmakuWindow";

    /**
     * 新观众进房后延迟订阅弹幕的时间（毫秒）。
     * 首屏要建 SFU 拉流、渲染聊天列表，此时涌入弹幕没有意义；
     * 延迟期间产生的弹幕不补发（本服务不提供历史回放），
     * 效果就是「新用户从 2 秒后开始看弹幕，之前的看不到」。
     */
    private static final long DANMAKU_SUBSCRIBE_DELAY_MS = 2000L;

    /** 上次调度延迟订阅的记录（{@code roomId@timestamp}），同一房间 2s 内重复 join 只调度一次 */
    private static final String DANMAKU_TIMER_ATTR = "liveDanmakuScheduledAt";

    /**
     * 弹幕延迟订阅调度器。与房间清理分开，避免清理任务排队拖慢新用户进房。
     * 每个任务只做一次频道注册（O(1)），2 条线程足够支撑高并发进房。
     */
    private static final ScheduledExecutorService DANMAKU_SUBSCRIBER =
            Executors.newScheduledThreadPool(2, r -> {
                Thread t = new Thread(r, "live-danmaku-subscriber");
                t.setDaemon(true);
                return t;
            });

    @PreDestroy
    public void shutdownSchedulers() {
        ROOM_CLEANER.shutdownNow();
        ROOM_TTL_RENEWER.shutdownNow();
        VIEWER_COUNT_TICKER.shutdownNow();
        DANMAKU_SUBSCRIBER.shutdownNow();
    }

    /**
     * 启动房间 TTL 续期任务。
     * <p>不依赖前端心跳：直播页不会发送 heartbeat 消息，若只在收到 heartbeat 时续期，
     * 开播 600s 后 Redis 中的房间元数据必然过期，房间从 {@code get_live_rooms} 列表中消失
     * 而主播实际仍在推流。因此由服务端按主播 session 存活状态主动续期：
     * 主播在线 → 定时续期；主播断开 → endRoom 立即删 key；
     * 节点崩溃 → 无人续期 → TTL 自然兜底清理，不产生脏房间。
     */
    @PostConstruct
    public void startRoomTtlRenewer() {
        ROOM_TTL_RENEWER.scheduleWithFixedDelay(
                this::renewActiveRoomTtls,
                ROOM_RENEW_INTERVAL_SECONDS,
                ROOM_RENEW_INTERVAL_SECONDS,
                TimeUnit.SECONDS);
    }

    /** 按秒汇总并广播观众数（只在数值变化时推送，避免空转帧） */
    @PostConstruct
    public void startViewerCountBroadcaster() {
        VIEWER_COUNT_TICKER.scheduleWithFixedDelay(
                this::flushViewerCounts,
                VIEWER_COUNT_INTERVAL_SECONDS,
                VIEWER_COUNT_INTERVAL_SECONDS,
                TimeUnit.SECONDS);
    }

    /**
     * 进房 / 离房时立即发布一次人数变化。
     *
     * 不能只把新总数写回 roomInfo.viewers 就完事：每秒 flush 是根据「当前总数与缓存里的旧值是否不同」
     * 决定是否广播的，先把缓存改成新值会让第一次进房（0 -> 1）和最后一人离房（1 -> 0）
     * 的变化被吞掉，主播端就会一直显示 0（或残留 1）。这里主动广播一次，flush 仍负责后续兜底。
     */
    private void publishViewerCountIfChanged(String roomId, RoomInfo roomInfo) {
        if (roomId == null || roomInfo == null) {
            return;
        }
        int total = viewerCounter.total(roomId);
        if (total == roomInfo.viewers) {
            return;
        }
        roomInfo.viewers = total;
        LiveStreamMessage countMsg = new LiveStreamMessage();
        countMsg.setType("viewer_count");
        countMsg.setRoomId(roomId);
        countMsg.setCount(total);
        // 人数是房间级状态，走聊天频道：主播与观众都要看到，且不该占用弹幕预算
        fanoutEngine.broadcast(chatChannel(roomId), countMsg.toJson());
    }

    private void flushViewerCounts() {
        try {
            Set<String> rooms = new HashSet<>(roomSessions.keySet());
            rooms.addAll(liveRooms.keySet());
            // 只汇总本节点有房间信息的房间：一次 totals（pipeline + 1s 缓存），
            // 替代原先每房间一次强制 refresh → 每房间每秒一次 HGETALL
            Map<String, RoomInfo> infos = new HashMap<>();
            for (String roomId : rooms) {
                RoomInfo info = roomInfos.get(roomId);
                if (info != null) {
                    infos.put(roomId, info);
                }
            }
            Map<String, Integer> totals = viewerCounter.totals(infos.keySet());
            for (Map.Entry<String, RoomInfo> entry : infos.entrySet()) {
                String roomId = entry.getKey();
                RoomInfo info = entry.getValue();
                int total = totals.getOrDefault(roomId, 0);
                if (total != info.viewers) {
                    info.viewers = total;
                    LiveStreamMessage countMsg = new LiveStreamMessage();
                    countMsg.setType("viewer_count");
                    countMsg.setRoomId(roomId);
                    countMsg.setCount(total);
                    // 人数是房间级状态，走聊天频道：主播与观众都要看到，且不该占用弹幕预算
                    fanoutEngine.broadcast(chatChannel(roomId), countMsg.toJson());
                }
                // 本节点已无观众且不托管主播：摘掉本地缓存，避免房间号长期驻留
                Set<WebSocketSession> sessions = roomSessions.get(roomId);
                if ((sessions == null || sessions.isEmpty()) && !liveRooms.containsKey(roomId)) {
                    if (sessions != null) {
                        roomSessions.remove(roomId, sessions);
                    }
                    roomInfos.remove(roomId, info);
                }
            }
        } catch (Exception e) {
            // 单次失败不影响下一拍，Redis 抖动时人数短暂不动是可接受的降级
            log.warn("观众数汇总广播异常: {}", e.getMessage());
        }
    }

    /** 遍历本节点持有主播 session 的活跃房间，批量续期 Redis TTL（N 个房间只 1 次 pipeline） */
    private void renewActiveRoomTtls() {
        try {
            List<String> activeRoomIds = new ArrayList<>();
            for (Map.Entry<String, WebSocketSession> entry : liveRooms.entrySet()) {
                WebSocketSession host = entry.getValue();
                if (host != null && host.isOpen()) {
                    activeRoomIds.add(entry.getKey());
                }
            }
            if (!activeRoomIds.isEmpty()) {
                renewRoomTtls(activeRoomIds);
            }
            // 观众 hash 的 TTL 由「本节点还有观众」独立决定：
            // 主播在别的节点时，本节点也要续期自己那部分计数
            for (Map.Entry<String, Set<WebSocketSession>> entry : roomSessions.entrySet()) {
                if (!entry.getValue().isEmpty()) {
                    viewerCounter.renewTtl(entry.getKey());
                }
            }
        } catch (Exception e) {
            // 单次续期失败不影响下一轮，Redis 短暂不可用时 TTL 尚有 10 分钟余量
            log.warn("直播房间 TTL 续期异常: {}", e.getMessage());
        }
    }

    /**
     * 批量续期：一次 pipeline 内完成每个房间的 EXPIRE 与 ZADD 索引补登记，
     * 解析 EXPIRE 结果，返回 false/0 的房间说明元数据已被 TTL 清理，按本地缓存重建。
     */
    private void renewRoomTtls(List<String> roomIds) {
        List<Object> results = stringRedisTemplate.executePipelined(
                (org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
                    for (String roomId : roomIds) {
                        connection.keyCommands().expire(
                                roomRedisKey(roomId).getBytes(StandardCharsets.UTF_8), ROOM_TTL_SECONDS);
                        // 平滑升级：存量房间可能还没有索引项，续期时幂等补登记
                        RoomInfo local = roomInfos.get(roomId);
                        long score = local != null && local.createdAt != null
                                ? local.createdAt.getTime() : System.currentTimeMillis();
                        connection.zSetCommands().zAdd(
                                ROOM_INDEX_KEY.getBytes(StandardCharsets.UTF_8), score,
                                roomId.getBytes(StandardCharsets.UTF_8));
                    }
                    return null;
                });
        if (results == null) {
            return;
        }
        // 每个房间一对结果：EXPIRE(true/false) + ZADD(Long)
        for (int i = 0; i < roomIds.size(); i++) {
            Object raw = i * 2 < results.size() ? results.get(i * 2) : null;
            boolean renewed = raw instanceof Boolean bool ? bool
                    : raw instanceof Number number && number.longValue() > 0;
            if (renewed) {
                continue;
            }
            String roomId = roomIds.get(i);
            RoomInfo roomInfo = roomInfos.get(roomId);
            if (roomInfo != null) {
                saveRoomToRedis(roomId, roomInfo);
                log.info("直播房间 {} 元数据已过期，按本地缓存重建", roomId);
            }
        }
    }

    /**
     * 注册直播消息处理函数
     */
    @PostConstruct
    public void registerCrossNodeHandler() {
        // 注册 SFU Node 主动事件路由：把 new_producer / stream_ended 等按房间内用户回发到其浏览器 session。
        // sfu-server 的 room.sessions 以 username 为键、值是「该用户信令来源的那条内部连接」，
        // 因此事件天然回到持有该用户的业务节点，本节点直接本地查 session 即可。
        sfuInternalClient.setEventConsumer((roomId, username, type, data) -> {
            // 媒体面已经没了（worker 崩溃 / 主播离开 / 房间被回收）：必须同步收敛业务状态。
            // 旧实现只把它当成一条 sfu_event 转给浏览器，liveRooms、Redis 元数据、观众计数
            // 全都停在「直播中」，房间列表还在、点进去是黑屏。
            if ("stream_ended".equals(type)) {
                handleSfuStreamEnded(roomId, data);
                return;
            }
            WebSocketSession target = findSessionInRoom(roomId, username);
            if (target == null || !target.isOpen()) return;
            Map<String, Object> event = new HashMap<>();
            event.put("type", "sfu_event");
            event.put("sfuEvent", type);
            event.put("data", data);
            try {
                safeSendMessage(target, new TextMessage(STATIC_MAPPER.writeValueAsString(event)));
            } catch (IOException ignored) {
            }
        });

        // 弹幕帧：只投递给订阅了弹幕频道的观众（主播与已关闭弹幕的观众不在该频道）
        redisMessageSubscriber.registerHandler("live_danmaku", (msg, raw) -> {
            String targetGroup = msg.getTargetGroup();
            String payload = msg.getMessagePayload();
            if (targetGroup == null || payload == null) return;
            // 只入队，不在 Redis 订阅线程里遍历观众、写 socket
            fanoutEngine.broadcast(danmakuChannel(targetGroup), payload);
        });

        // 直播间消息帧：房间内所有人（含主播），每条连接都会收到
        redisMessageSubscriber.registerHandler("live_chat", (msg, raw) -> {
            String targetGroup = msg.getTargetGroup();
            String payload = msg.getMessagePayload();
            if (targetGroup == null || payload == null) return;
            fanoutEngine.broadcast(chatChannel(targetGroup), payload);
        });

        // 定向事件（观众进出通知主播）：广播到所有节点，只有持有该主播连接的节点能命中。
        // 订阅端本身会跳过发送节点，不存在自投重复。
        redisMessageSubscriber.registerHandler("live_event", (msg, raw) -> {
            String payload = msg.getMessagePayload();
            String targetUser = msg.getTargetUser();
            if (payload == null || targetUser == null) return;
            try {
                LiveStreamMessage event = LiveStreamMessage.fromJson(payload);
                WebSocketSession target = findSessionInRoom(event.getRoomId(), targetUser);
                if (target != null && target.isOpen()) {
                    sendJson(target, payload);
                }
            } catch (Exception e) {
                log.warn("处理直播定向事件失败: target={}, error={}", targetUser, e.getMessage());
            }
        });

        // 两条通道各自的帧出口：合批器每 50ms 调一次，本地扇出 + 跨节点广播
        danmakuBatcher.setFrameSink((roomId, frameJson) ->
                publishFrame("live_danmaku", danmakuChannel(roomId), roomId, frameJson, "弹幕"));
        chatBatcher.setFrameSink((roomId, frameJson) ->
                publishFrame("live_chat", chatChannel(roomId), roomId, frameJson, "聊天"));
    }

    /** 帧广播：本地扇出到指定频道 + 按 handlerType 跨节点发布 */
    private void publishFrame(String handlerType, String channel, String roomId, String frameJson, String label) {
        try {
            fanoutEngine.broadcast(channel, frameJson);
            redisMessagePublisher.publishToGroupAsync(handlerType, roomId, frameJson);
        } catch (Exception e) {
            log.warn("{}帧广播失败: room={}, error={}", label, roomId, e.getMessage());
        }
    }

    // 房间信息类（包级可见：便于对字段解析做单测）
    static class RoomInfo {
        String id;
        String title;
        String description;
        String host;
        /** 主播所在业务节点；跨节点加入 / 结束直播的归属判定依据 */
        String hostNode;
        /** 各节点观众数汇总值，由 1s 定时任务刷新 */
        volatile int viewers;
        Date createdAt;

        public Map<String, Object> toMap() {
            Map<String, Object> map = new HashMap<>();
            map.put("id", id);
            map.put("title", title);
            map.put("description", description);
            map.put("host", host);
            map.put("viewers", viewers);
            map.put("createdAt", createdAt);
            return map;
        }
    }

    // 存储所有直播房间: roomId -> 主播session（仅本节点托管的主播）
    private final ConcurrentMap<String, WebSocketSession> liveRooms = new ConcurrentHashMap<>();

    // 存储观众路由: roomId -> (username -> session)，用于 SFU 事件与定向消息
    private final ConcurrentMap<String, Map<String, WebSocketSession>> audiences = new ConcurrentHashMap<>();

    // 本节点观众成员表: roomId -> 本节点全部观众 session。
    // 与 audiences 分开维护：同一账号多标签页时 audiences 只留最近一个连接用于路由，
    // 而观众数与房间结束清理必须按「连接」粒度统计，不能按账号去重。
    private final ConcurrentMap<String, Set<WebSocketSession>> roomSessions = new ConcurrentHashMap<>();

    // 存储房间信息（本地热点缓存，权威在 Redis）
    private final ConcurrentMap<String, RoomInfo> roomInfos = new ConcurrentHashMap<>();

    /**
     * 正在按「SFU 上报的房间失效」收敛的房间。
     * worker 崩溃时 sfu-server 会给房间内每个用户各推一条 stream_ended，
     * 这里做去重，避免同一个房间被反复 endRoom（重复删 Redis / 重复广播结束事件）。
     */
    private final Set<String> sfuEndedRooms = ConcurrentHashMap.newKeySet();

    // 存储session到roomId的映射
    private final ConcurrentMap<WebSocketSession, String> sessionToRoom = new ConcurrentHashMap<>();

    // 存储session到username的映射
    private final ConcurrentMap<WebSocketSession, String> sessionToUser = new ConcurrentHashMap<>();

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        SessionRegistry.get().register(channel(), session);
        String username = (String) session.getAttributes().get("username");
        sessionToUser.put(session, username);
    }

    @Override
    public String channel() {
        return "/wss/live-stream";
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String payload = message.getPayload();
        LiveStreamMessage msg = LiveStreamMessage.fromJson(payload);

        switch (msg.getType()) {
            case "create_room":
                handleCreateRoom(session, msg);
                break;
            case "join_room":
                handleJoinRoom(session, msg);
                break;
            case "leave_room":
                handleLeaveRoom(session);
                break;
            case "end_stream":
                handleEndStream(session);
                break;
            case "heartbeat":
                // 前端若发送心跳则顺带续期；房间保活主路径是服务端定时续期，不依赖此分支
                handleHeartbeat(session);
                break;
            case "get_live_rooms":
                handleGetLiveRooms(session);
                break;
            case "get_viewer_count":
                handleGetViewerCount(session, msg);
                break;
            case "chat_message":
                handleChatMessage(session, msg);
                break;
            case "set_danmaku":
                handleSetDanmaku(session, msg);
                break;
            default:
                // SFU 媒体信令：类型以 sfu_ 开头（如 sfu_get_router_rtp_capabilities），
                // 浏览器经本服务全中转透传到 sfu-server，不参与聊天/房间业务
                if (msg.getType() != null && msg.getType().startsWith("sfu_")) {
                    handleSfuSignal(session, msg);
                }
                break;
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws IOException {
        SessionRegistry.get().unregister(channel(), session);
        String roomId = sessionToRoom.get(session);
        if (roomId == null) return;

        // 先退订房间的两条频道，避免连接关闭后仍被扇出投递
        fanoutEngine.unregister(session.getId(), chatChannel(roomId));
        fanoutEngine.unregister(session.getId(), danmakuChannel(roomId));

        // 如果是主播断开
        if (liveRooms.get(roomId) != null && liveRooms.get(roomId).equals(session)) {
            // 延迟 5 秒再清理房间（给重连留时间），任务在共享调度器上排队执行
            ROOM_CLEANER.schedule(() -> {
                // 再次检查主播是否真的没有重连（可能已重连到本节点，也可能迁移到其他节点）
                if (liveRooms.get(roomId) != null && liveRooms.get(roomId).equals(session)) {
                    try {
                        endRoomIfHost(roomId, session);
                    } catch (IOException e) {
                        // 房间状态已失效，无需补偿处理
                    }
                }
            }, 5, TimeUnit.SECONDS);
        } else {
            // 观众断开，直接清理
            handleLeaveRoom(session);
        }
    }

    /**
     * 弹幕入口：不直接扇出，交给合批器做采样 + 合帧。
     *
     * <p>发送者本人的可见性不依赖广播：前端发送时先本地插入占位消息，
     * 服务端只回 {@code chat_ack} 确认受理（含打码后的文本）。
     * 因此这条弹幕被采样丢弃时，发送者照样看得见，其他人看不到 —— 正是预期语义。</p>
     */
    private void handleChatMessage(WebSocketSession session, LiveStreamMessage msg) throws IOException {
        String roomId = sessionToRoom.get(session);
        if (roomId == null) {
            sendError(session, "您不在任何房间中");
            return;
        }

        String username = sessionToUser.get(session);
        if (username == null) {
            sendError(session, "无法识别用户身份");
            return;
        }

        if (msg.getMessage() == null || msg.getMessage().trim().isEmpty()) {
            sendError(session, "消息内容不能为空");
            return;
        }

        // 与其它文本通道一致：广播前统一打码（跨节点发布的是已打码内容）
        String filteredMessage = sensitiveWordService.filter(msg.getMessage().trim());

        // 单用户限流同样按「超过阈值就采样」处理：不报错，只回 accepted=false。
        // 发送者本地仍看得见自己那条，其他人看不到 —— 与房间级采样语义一致，
        // 也避免刷屏时用错误提示打断发送者（他本来就不会被广播）。
        if (!allowSend(session)) {
            LiveStreamMessage limited = new LiveStreamMessage();
            limited.setType("chat_ack");
            limited.setRoomId(roomId);
            limited.setClientId(msg.getClientId());
            limited.setSeq(0L);
            limited.setAccepted(false);
            limited.setMessage(filteredMessage);
            sendJson(session, limited.toJson());
            return;
        }

        // 主播消息绕过采样（主播发言价值高，必须送达）；其他消息统一「超过阈值就采样」
        boolean isHost = liveRooms.get(roomId) != null && liveRooms.get(roomId).equals(session);

        // 同一句话进两条通道，各自独立副本：两个合批器会分别写入 seq，
        // 共用同一对象会让先 flush 的那帧带上另一条通道的序号。
        // 弹幕副本不带昵称：飘屏只显示正文（B 站做法），也省掉一次昵称查询。
        LiveStreamMessage chatItem = buildChatItem(roomId, username, filteredMessage, isHost, msg.getClientId(), true);
        LiveStreamMessage danmakuItem = buildChatItem(roomId, username, filteredMessage, isHost, msg.getClientId(), false);

        // 聊天通道：高预算，超出窗口预算时按比例采样（主播消息豁免）；主播也在这条通道上
        long seq = chatBatcher.offer(roomId, chatItem, isHost);
        // 弹幕通道：低预算随机采样；主播未订阅该频道，观众关弹幕后也不再收到
        danmakuBatcher.offer(roomId, danmakuItem, isHost);

        // 回执走直发通道，不占用两条合批队列
        LiveStreamMessage ack = new LiveStreamMessage();
        ack.setType("chat_ack");
        ack.setRoomId(roomId);
        ack.setClientId(msg.getClientId());
        ack.setSeq(seq);
        // accepted 表示「进入聊天列表帧」，而不是「被弹幕采样保留」
        ack.setAccepted(seq > 0L);
        ack.setMessage(filteredMessage);
        sendJson(session, ack.toJson());
    }

    /**
     * 切换弹幕开关。
     *
     * <p>关闭 = 退订弹幕频道，服务端不再为这条连接投递任何弹幕帧；
     * 聊天列表走独立频道，不受影响。这是「真关闭」而非前端隐藏：
     * 该用户从此不参与弹幕扇出，也不占用其出站队列。</p>
     */
    private void handleSetDanmaku(WebSocketSession session, LiveStreamMessage msg) throws IOException {
        String roomId = sessionToRoom.get(session);
        if (roomId == null) {
            sendError(session, "您不在任何房间中");
            return;
        }
        boolean enabled = applyDanmakuPreference(session, roomId, msg.getDanmakuEnabled());

        LiveStreamMessage ack = new LiveStreamMessage();
        ack.setType("danmaku_state");
        ack.setRoomId(roomId);
        ack.setDanmakuEnabled(enabled);
        sendJson(session, ack.toJson());
    }

    /**
     * 应用弹幕偏好：订阅 / 退订弹幕频道。
     * 主播永远返回 false —— 主播只该看见直播间消息，不该看见飘屏弹幕。
     */
    private boolean applyDanmakuPreference(WebSocketSession session, String roomId, Boolean enabled) {
        WebSocketSession host = liveRooms.get(roomId);
        boolean on = (enabled == null || Boolean.TRUE.equals(enabled)) && !session.equals(host);
        session.getAttributes().put(DANMAKU_ATTR, on);
        // 用户主动切换后，之前排队中的延迟订阅任务已无意义
        session.getAttributes().remove(DANMAKU_TIMER_ATTR);
        if (on) {
            fanoutEngine.register(session, danmakuChannel(roomId));
        } else {
            fanoutEngine.unregister(session.getId(), danmakuChannel(roomId));
        }
        return on;
    }

    /**
     * 新观众进房：聊天频道立即生效，弹幕频道延迟 {@link #DANMAKU_SUBSCRIBE_DELAY_MS} 再订阅。
     *
     * <p>这 2 秒内的弹幕不会补发 —— 本服务不存历史弹幕，频道订阅只对「订阅之后」的帧生效，
     * 因此效果就是「新用户进来后 2 秒才开始看弹幕」。
     * 聊天列表不受影响，进房立刻可见。</p>
     *
     * <p>节流：同一连接 2 秒内重复 join 只调度一次。任务执行时会重新校验
     * 连接存活、仍在同一房间、偏好仍为开启，任一不满足就放弃订阅。</p>
     */
    private void scheduleDanmakuSubscribe(WebSocketSession session, String roomId, Boolean enabled) {
        boolean wanted = enabled == null || Boolean.TRUE.equals(enabled);
        session.getAttributes().put(DANMAKU_ATTR, wanted);
        if (!wanted) {
            return;
        }

        long now = System.currentTimeMillis();
        // 节流按「房间 + 时间」记录：同一房间 2s 内重复 join 只调度一次，
        // 但切到别的房间必须重新调度，否则新房间的弹幕永远不会订阅。
        Object previous = session.getAttributes().get(DANMAKU_TIMER_ATTR);
        if (previous instanceof String token) {
            int sep = token.lastIndexOf('@');
            if (sep > 0 && token.substring(0, sep).equals(roomId)) {
                try {
                    if (now - Long.parseLong(token.substring(sep + 1)) < DANMAKU_SUBSCRIBE_DELAY_MS) {
                        return;
                    }
                } catch (NumberFormatException ignored) {
                    // 属性损坏：当作没调度过，重新走一次
                }
            }
        }
        session.getAttributes().put(DANMAKU_TIMER_ATTR, roomId + "@" + now);

        DANMAKU_SUBSCRIBER.schedule(() -> {
            try {
                if (!session.isOpen()) return;
                if (!roomId.equals(sessionToRoom.get(session))) return;
                if (!Boolean.TRUE.equals(session.getAttributes().get(DANMAKU_ATTR))) return;
                fanoutEngine.register(session, danmakuChannel(roomId));
            } catch (Exception e) {
                log.warn("延迟订阅弹幕失败: room={}, error={}", roomId, e.getMessage());
            }
        }, DANMAKU_SUBSCRIBE_DELAY_MS, TimeUnit.MILLISECONDS);
    }

    /** 构造一条投递项（两条通道各用一份，避免并发写 seq 互相覆盖）。
     *
     * @param withNickname 是否带展示昵称。聊天列表需要；飘屏不需要 ——
     *                     弹幕只有正文，不挂任何用户标识。
     */
    private LiveStreamMessage buildChatItem(String roomId, String username, String text,
                                            boolean isHost, String clientId, boolean withNickname) {
        LiveStreamMessage item = new LiveStreamMessage();
        item.setType("chat_message");
        item.setRoomId(roomId);
        item.setUsername(username);
        if (withNickname) {
            item.setNickname(nicknameService.of(username));
        }
        item.setMessage(text);
        item.setIsHost(isHost);
        item.setClientId(clientId);
        return item;
    }

    /** 单用户滑动窗口限流（配额挂在 session 属性上，连接关闭自动回收） */
    private boolean allowSend(WebSocketSession session) {
        Object attr = session.getAttributes().get(USER_WINDOW_ATTR);
        if (attr instanceof SendWindow window) {
            return window.tryAcquire();
        }
        SendWindow created = new SendWindow(USER_MSG_PER_SECOND);
        Object previous = session.getAttributes().putIfAbsent(USER_WINDOW_ATTR, created);
        return previous instanceof SendWindow window ? window.tryAcquire() : created.tryAcquire();
    }

    private static final class SendWindow {
        private final int limit;
        private long windowStart = System.currentTimeMillis();
        private int used;

        private SendWindow(int limit) {
            this.limit = limit;
        }

        private synchronized boolean tryAcquire() {
            long now = System.currentTimeMillis();
            if (now - windowStart >= 1000L) {
                windowStart = now;
                used = 0;
            }
            if (used >= limit) {
                return false;
            }
            used++;
            return true;
        }
    }

    private void handleCreateRoom(WebSocketSession session, LiveStreamMessage msg) throws IOException {
        String roomId = msg.getRoomId();
        String username = sessionToUser.get(session);
        if (roomId == null || roomId.isBlank()) {
            sendError(session, "房间号不能为空");
            return;
        }

        // 同一个连接已经在某个房间中时，必须先结束当前直播，避免同时订阅多个房间频道
        if (sessionToRoom.get(session) != null) {
            sendError(session, "请先结束当前直播再创建新房间");
            return;
        }

        // 如果房间已存在，且主播不是当前用户，拒绝创建
        if (liveRooms.containsKey(roomId)) {
            WebSocketSession existingHost = liveRooms.get(roomId);
            if (!existingHost.equals(session)) {
                safeSendMessage(session, new TextMessage("{\"type\":\"error\",\"message\":\"房间已存在\"}"));
                return;
            }
        }

        // 创建房间：优先从 Redis 恢复元数据（服务重启/换节点重连，标题/描述/创建时间不丢）
        RoomInfo roomInfo = loadRoomFromRedis(roomId);
        if (roomInfo == null) {
            roomInfo = new RoomInfo();
            roomInfo.id = roomId;
            roomInfo.title = msg.getTitle();
            roomInfo.description = msg.getDescription();
            roomInfo.createdAt = new Date();
        } else if (roomInfo.host != null && !roomInfo.host.equals(username)) {
            // 跨节点：房间号已被别人的直播占用，不能因为本节点没有该房间就放行
            sendError(session, "房间已存在");
            return;
        }

        // 主播归属本节点（含从其他节点迁移过来的重连）
        roomInfo.host = username;
        roomInfo.hostNode = nodeIdentity.getNodeId();

        // 更新房间数据
        liveRooms.put(roomId, session);
        SessionRegistry.get().setRole(channel(), session.getId(), "host");
        roomSessions.computeIfAbsent(roomId, key -> ConcurrentHashMap.newKeySet());
        roomInfos.put(roomId, roomInfo);
        sessionToRoom.put(session, roomId);
        // 主播只订阅直播间消息通道：弹幕是给观众看的飘屏，主播侧不需要也不应看到
        fanoutEngine.register(session, chatChannel(roomId));
        session.getAttributes().put(DANMAKU_ATTR, Boolean.FALSE);

        // 主播迁移时保留原有观众数：其他节点的观众没有断线，不该被重置成 0
        roomInfo.viewers = viewerCounter.refresh(roomId);

        // 元数据写入 Redis 并设置 TTL，主播心跳持续续期
        saveRoomToRedis(roomId, roomInfo);

        // 返回成功响应
        safeSendMessage(session, new TextMessage("{\"type\":\"room_created\"}"));
    }

    private void handleJoinRoom(WebSocketSession session, LiveStreamMessage msg) throws IOException {
        String roomId = msg.getRoomId();
        String username = sessionToUser.get(session);
        if (roomId == null || roomId.isBlank()) {
            sendError(session, "房间号不能为空");
            return;
        }

        // 重复 join 幂等：不重复计数，直接回房态；顺带同步前端带来的弹幕偏好
        if (roomId.equals(sessionToRoom.get(session))) {
            applyDanmakuPreference(session, roomId, msg.getDanmakuEnabled());
            RoomInfo current = roomInfos.get(roomId);
            if (current != null) {
                sendJoinedRoom(session, current);
                return;
            }
        }

        // 房间存在性：本节点托管优先，否则以 Redis 元数据为准（跨节点加入）
        RoomInfo roomInfo;
        if (liveRooms.containsKey(roomId)) {
            roomInfo = roomInfos.get(roomId);
            if (roomInfo == null) {
                roomInfo = loadRoomFromRedis(roomId);
            }
        } else {
            roomInfo = loadRoomFromRedis(roomId);
        }
        if (roomInfo == null) {
            sendError(session, "房间不存在");
            return;
        }

        // 如果是主播自己加入，直接返回
        if (liveRooms.get(roomId) != null && liveRooms.get(roomId).equals(session)) {
            return;
        }

        // 观众切换房间时先退出旧房间，避免同时订阅两个房间频道
        String currentRoom = sessionToRoom.get(session);
        if (currentRoom != null) {
            if (session.equals(liveRooms.get(currentRoom))) {
                sendError(session, "主播不能加入其他直播间");
                return;
            }
            handleLeaveRoom(session);
        }

        // 添加到观众列表
        audiences.computeIfAbsent(roomId, key -> new ConcurrentHashMap<>()).put(username, session);
        roomSessions.computeIfAbsent(roomId, key -> ConcurrentHashMap.newKeySet()).add(session);
        SessionRegistry.get().setRole(channel(), session.getId(), "audience");
        sessionToRoom.put(session, roomId);
        // 聊天通道必订，进房即可见；弹幕通道延迟 2 秒订阅（这 2 秒内的弹幕不补发）
        fanoutEngine.register(session, chatChannel(roomId));
        scheduleDanmakuSubscribe(session, roomId, msg.getDanmakuEnabled());

        // 观众数按节点计数后汇总，推送由 1s 定时任务统一节流；
        // 缓存命中时直接读本地汇总值；缓存缺失（首次进房或已过期）才会回源一次 HGETALL
        viewerCounter.join(roomId);
        // 立即发布 0 -> 1 的变化；不能只写缓存，否则下一次 flush 看不到差异
        publishViewerCountIfChanged(roomId, roomInfo);

        // 先写入汇总人数再入缓存：避免 1s 定时任务把默认 viewers=0 当成真实人数广播
        roomInfos.put(roomId, roomInfo);

        // 通知主播有新观众加入（主播可能在别的节点）
        notifyHost(roomId, audienceEvent("audience_joined", roomId, username));

        sendJoinedRoom(session, roomInfo);
    }

    private void sendJoinedRoom(WebSocketSession session, RoomInfo roomInfo) {
        LiveStreamMessage response = new LiveStreamMessage();
        response.setType("joined_room");
        response.setRoomId(roomInfo.id);
        response.setTitle(roomInfo.title != null ? roomInfo.title : "");
        response.setDescription(roomInfo.description != null ? roomInfo.description : "");
        response.setHost(roomInfo.host != null ? roomInfo.host : "");
        response.setViewers(roomInfo.viewers);
        Object danmakuFlag = session.getAttributes().get(DANMAKU_ATTR);
        response.setDanmakuEnabled(danmakuFlag == null || Boolean.TRUE.equals(danmakuFlag));
        sendJson(session, response.toJson());
    }

    private LiveStreamMessage audienceEvent(String type, String roomId, String username) {
        LiveStreamMessage event = new LiveStreamMessage();
        event.setType(type);
        event.setRoomId(roomId);
        event.setUsername(username);
        event.setNickname(nicknameService.of(username));
        return event;
    }

    /**
     * 把「观众进出」这类房间内定向事件送到主播手上。
     * 主播不在本节点时按 {@code hostNode} 定向投递，避免跨节点后主播侧失去观众列表。
     */
    private void notifyHost(String roomId, LiveStreamMessage event) {
        WebSocketSession host = liveRooms.get(roomId);
        if (host != null && host.isOpen()) {
            sendJson(host, event.toJson());
            return;
        }
        RoomInfo info = roomInfos.get(roomId);
        if (info == null) {
            info = loadRoomFromRedis(roomId);
        }
        if (info == null || info.host == null || info.hostNode == null) {
            return;
        }
        if (nodeIdentity.getNodeId().equals(info.hostNode)) {
            // 主播归属本节点但连接已断：房间正在走断线清理，无需投递
            return;
        }
        redisMessagePublisher.publishToUser("live_event", info.host, event.toJson());
    }

    private void handleGetLiveRooms(WebSocketSession session) throws IOException {
        // 房间列表以 Redis 为权威（跨节点一致），观众数为各节点汇总值
        List<Map<String, Object>> roomsList = listRoomsFromRedis();

        LiveStreamMessage response = new LiveStreamMessage();
        response.setType("live_rooms");
        response.setRooms(roomsList);
        sendJson(session, response.toJson());
    }

    /** 主播心跳：续期房间 TTL，防止活跃房间被超时清理；观众心跳不续期，避免掩盖主播断线 */
    private void handleHeartbeat(WebSocketSession session) {
        String roomId = sessionToRoom.get(session);
        if (roomId == null) return;
        if (liveRooms.get(roomId) != null && liveRooms.get(roomId).equals(session)) {
            renewRoomTtl(roomId);
        }
    }

    private void handleGetViewerCount(WebSocketSession session, LiveStreamMessage msg) throws IOException {
        String roomId = msg.getRoomId();
        if (roomId == null) {
            return;
        }
        LiveStreamMessage response = new LiveStreamMessage();
        response.setType("viewer_count");
        response.setCount(viewerCounter.total(roomId));
        sendJson(session, response.toJson());
    }

    /**
     * 线程安全的单条消息发送：对同一 session 串行化，且在 isOpen 才发送。
     * 所有向浏览器 session 的写操作必须走这里，禁止直接 session.sendMessage，
     * 否则并发关闭/多个线程同时写会触发 Tomcat TEXT_PARTIAL_WRITING / session closed 异常。
     */
    private void sendJson(WebSocketSession session, String json) {
        if (session == null || !session.isOpen()) {
            return;
        }
        synchronized (session) {
            try {
                session.sendMessage(new TextMessage(json));
            } catch (Exception ignored) {
                // 发送失败（连接已断）由连接关闭回调兜底清理
            }
        }
    }

    private void closeQuietly(WebSocketSession session) {
        if (session == null || !session.isOpen()) {
            return;
        }
        try {
            session.close();
        } catch (Exception ignored) {
        }
    }

    private void safeSendMessage(WebSocketSession session, TextMessage message) throws IOException {
        if (session == null || !session.isOpen()) {
            return;
        }

        synchronized (session) {  // 对session对象加锁
            try {
                session.sendMessage(message);
            } catch (IOException e) {
                try {
                    session.close();
                } catch (IOException ex) {
                    // 记录日志
                }
                handleLeaveRoom(session);
            }
        }
    }

    private void handleLeaveRoom(WebSocketSession session) throws IOException {
        SessionRegistry.get().setRole(channel(), session.getId(), null);
        String roomId = sessionToRoom.remove(session);
        if (roomId == null) return;

        // 退订房间的两条频道，避免离开后仍被扇出投递
        fanoutEngine.unregister(session.getId(), chatChannel(roomId));
        fanoutEngine.unregister(session.getId(), danmakuChannel(roomId));

        // 如果是主播离开，关闭整个房间
        if (liveRooms.get(roomId) != null && liveRooms.get(roomId).equals(session)) {
            endRoomIfHost(roomId, session);
            return;
        }

        // 观众离开
        String username = sessionToUser.get(session);
        // 通知 sfu-server 清理该用户的媒体资源（producer/consumer/transport）。
        // 带上 session id 作为连接实例 id：同一账号在别的标签页看同一场直播时，
        // 只释放当前标签页自己的 transport，不会把另一端的流掐掉。
        sfuInternalClient.leaveRoom(roomId, username, session.getId());

        Set<WebSocketSession> sessions = roomSessions.get(roomId);
        if (sessions != null) {
            sessions.remove(session);
        }
        Map<String, WebSocketSession> roomAudiences = audiences.get(roomId);
        if (roomAudiences != null) {
            // 两参数 remove：只在映射仍指向本连接时移除，避免同名多标签页互相踢掉
            roomAudiences.remove(username, session);
        }

        viewerCounter.leave(roomId);
        // 最后一位观众离开时同样要主动广播 1 -> 0，避免主播端人数残留
        publishViewerCountIfChanged(roomId, roomInfos.get(roomId));

        // 通知主播有观众离开（主播可能在别的节点）
        notifyHost(roomId, audienceEvent("audience_left", roomId, username));
    }

    private void handleEndStream(WebSocketSession session) throws IOException {
        String roomId = sessionToRoom.get(session);
        if (roomId == null) return;

        // 只有主播可以结束直播
        if (liveRooms.get(roomId) != null && liveRooms.get(roomId).equals(session)) {
            endRoomIfHost(roomId, session);
        }
    }

    /**
     * 结束房间的入口：先做归属校验，再决定「全局销毁」还是「只摘本节点旧主播」。
     *
     * <p>这是多节点下最容易踩的坑：主播在 A 节点断线后 5s 内重连到 B 节点，
     * B 已把 {@code hostNode} 改写成自己；此时 A 的延迟清理如果直接删 Redis key 并
     * {@code close_room}，会把 B 上刚恢复的直播连媒体链路一起打死。
     * 因此这里以 Redis 中的 {@code hostNode} 为准，非归属节点只清理本地映射。</p>
     */
    private void endRoomIfHost(String roomId, WebSocketSession expectedHost) throws IOException {
        WebSocketSession host = liveRooms.get(roomId);
        if (expectedHost != null && !expectedHost.equals(host)) {
            // 本节点已有新连接接管，旧连接的清理任务直接放弃
            return;
        }

        RoomInfo info = roomInfos.get(roomId);
        String hostNode = info != null ? info.hostNode : null;
        if (hostNode == null) {
            RoomInfo persisted = loadRoomFromRedis(roomId);
            hostNode = persisted != null ? persisted.hostNode : null;
        }
        String localNode = nodeIdentity.getNodeId();
        if (hostNode != null && !hostNode.equals(localNode)) {
            detachLocalHost(roomId, host);
            return;
        }

        WebSocketSession hostSession;
        Set<WebSocketSession> sessions;
        synchronized (liveRooms) {
            // 锁内只做本地映射摘除（纯内存 O(1)）：调用方 afterConnectionClosed 看到映射已空即直接返回，
            // 不会再次触发 endRoom / 向已关闭 session 发消息。
            // SFU / Redis 调用一律移到锁外：否则一次 SFU 或 Redis 抖动会让所有房间的结束操作互相串行阻塞
            sessions = roomSessions.remove(roomId);
            audiences.remove(roomId);
            hostSession = liveRooms.remove(roomId);
            roomInfos.remove(roomId);
            if (hostSession != null) {
                sessionToRoom.remove(hostSession);
            }
            if (sessions != null) {
                for (WebSocketSession audience : sessions) {
                    sessionToRoom.remove(audience);
                }
            }
        }

        // 锁外依次清理外部资源：先通知 SFU 销毁媒体链路，再删 Redis 元数据，
        // 最后清观众计数与合批缓冲；单步失败只记日志，不阻断后续清理
        try {
            sfuInternalClient.closeRoom(roomId);
        } catch (Exception e) {
            log.warn("关闭直播房间媒体链路失败: room={}, error={}", roomId, e.getMessage());
        }
        try {
            deleteRoomFromRedis(roomId);
        } catch (Exception e) {
            log.warn("删除直播房间元数据失败: room={}, error={}", roomId, e.getMessage());
        }
        // 观众数按节点分布，房间结束后整片清掉（内部已自带异常降级）
        viewerCounter.clearRoom(roomId);
        // 两条通道的缓冲一并释放
        danmakuBatcher.removeRoom(roomId);
        chatBatcher.removeRoom(roomId);

        // 其他节点的观众由跨节点广播通知（订阅端跳过发送节点，本节点不会收到重复）。
        // 走 live_chat：房间内所有人都订阅了聊天频道，主播与观众都能收到结束事件。
        redisMessagePublisher.publishToGroupAsync("live_chat", roomId, "{\"type\":\"stream_ended\"}");

        // 通知本节点所有观众直播结束并关闭连接
        if (sessions != null) {
            for (WebSocketSession audience : sessions) {
                fanoutEngine.unregister(audience.getId(), chatChannel(roomId));
                fanoutEngine.unregister(audience.getId(), danmakuChannel(roomId));
                sendJson(audience, "{\"type\":\"stream_ended\"}");
                closeQuietly(audience);
            }
        }

        // 关闭主播会话
        if (hostSession != null) {
            fanoutEngine.unregister(hostSession.getId(), chatChannel(roomId));
            fanoutEngine.unregister(hostSession.getId(), danmakuChannel(roomId));
        }
        closeQuietly(hostSession);
    }

    /** 主播已迁移到其他节点：只摘掉本节点残留的主播映射，观众与房间元数据保留 */
    private void detachLocalHost(String roomId, WebSocketSession host) {
        if (host != null && liveRooms.remove(roomId, host)) {
            sessionToRoom.remove(host);
            fanoutEngine.unregister(host.getId(), chatChannel(roomId));
            fanoutEngine.unregister(host.getId(), danmakuChannel(roomId));
            closeQuietly(host);
        }
        log.info("主播已迁移到其他节点，本节点保留观众: room={}", roomId);
    }

    // ==================== 房间元数据 Redis 持久化 ====================
    // 设计：Redis 是房间元数据的权威存储（HSET 字段级 + TTL），
    //       roomInfos 仅作本地热点缓存；WebSocketSession 路由必须留在本地。
    //       viewers 由 LiveViewerCounter 按节点分布维护，不写进元数据 hash。

    static String roomRedisKey(String roomId) {
        return ROOM_KEY_PREFIX + roomId;
    }

    /** 房间元数据写入 Redis（Hash 字段级）并设置 TTL，同时登记到房间索引 */
    private void saveRoomToRedis(String roomId, RoomInfo roomInfo) {
        Map<String, String> fields = new HashMap<>();
        if (roomInfo.id != null) fields.put("id", roomInfo.id);
        if (roomInfo.title != null) fields.put("title", roomInfo.title);
        if (roomInfo.description != null) fields.put("description", roomInfo.description);
        if (roomInfo.host != null) fields.put("host", roomInfo.host);
        if (roomInfo.hostNode != null) fields.put("hostNode", roomInfo.hostNode);
        if (roomInfo.createdAt != null) fields.put("createdAt", String.valueOf(roomInfo.createdAt.getTime()));
        stringRedisTemplate.opsForHash().putAll(roomRedisKey(roomId), fields);
        stringRedisTemplate.expire(roomRedisKey(roomId), ROOM_TTL_SECONDS, TimeUnit.SECONDS);
        // ZADD 幂等：重复保存只会把 score 更新为创建时间，不会产生重复 member
        stringRedisTemplate.opsForZSet().add(ROOM_INDEX_KEY, roomId,
                roomInfo.createdAt == null ? System.currentTimeMillis() : roomInfo.createdAt.getTime());
    }

    /** 从 Redis 恢复房间元数据，不存在返回 null */
    private RoomInfo loadRoomFromRedis(String roomId) {
        return loadRoom(stringRedisTemplate, roomId);
    }

    /** 单房间读取（失败降级为 null，不把异常抛到 WS 线程） */
    static RoomInfo loadRoom(StringRedisTemplate redis, String roomId) {
        if (roomId == null || roomId.isBlank()) {
            return null;
        }
        try {
            return fromFields(roomId, redis.opsForHash().entries(roomRedisKey(roomId)));
        } catch (Exception e) {
            // 加入房间现在依赖 Redis 判存，Redis 抖动不能把异常抛到 WS 处理线程（会直接断连接）
            log.warn("读取直播房间元数据失败: room={}, error={}", roomId, e.getMessage());
            return null;
        }
    }

    /**
     * 批量读取房间元数据：一次 pipeline 完成 N 次 HGETALL，往返数与房间数无关。
     * 列表接口原先「SCAN 后逐房间 HGETALL」的 N 次往返就压在这里。
     */
    static Map<String, RoomInfo> loadRoomsFromRedis(StringRedisTemplate redis, List<String> roomIds) {
        Map<String, RoomInfo> result = new HashMap<>();
        if (roomIds == null || roomIds.isEmpty()) {
            return result;
        }
        try {
            List<Object> values = redis.executePipelined(
                    (org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
                        for (String roomId : roomIds) {
                            connection.hashCommands().hGetAll(
                                    roomRedisKey(roomId).getBytes(StandardCharsets.UTF_8));
                        }
                        return null;
                    });
            for (int i = 0; i < roomIds.size(); i++) {
                Object raw = i < values.size() ? values.get(i) : null;
                if (raw instanceof Map<?, ?> fields) {
                    RoomInfo info = fromFields(roomIds.get(i), fields);
                    if (info != null) {
                        result.put(roomIds.get(i), info);
                    }
                }
            }
        } catch (Exception e) {
            // 降级：pipeline 失败时退回逐房间读取，列表接口仍可用（只是变慢）
            log.warn("批量读取直播房间元数据失败: count={}, error={}", roomIds.size(), e.getMessage());
            for (String roomId : roomIds) {
                RoomInfo info = loadRoom(redis, roomId);
                if (info != null) {
                    result.put(roomId, info);
                }
            }
        }
        return result;
    }

    /**
     * 把 Hash 字段解析成房间元数据：单房间读取与 pipeline 批量读取共用，
     * 避免两份字段名/默认值逻辑再次分叉。pipeline 返回的键值可能是原始字节，统一归一化。
     */
    static RoomInfo fromFields(String roomId, Map<?, ?> rawFields) {
        if (rawFields == null || rawFields.isEmpty()) {
            return null;
        }
        Map<String, String> fields = new HashMap<>(rawFields.size());
        for (Map.Entry<?, ?> entry : rawFields.entrySet()) {
            String key = objToString(entry.getKey());
            if (key != null) {
                fields.put(key, objToString(entry.getValue()));
            }
        }
        RoomInfo info = new RoomInfo();
        info.id = fields.get("id");
        info.title = fields.get("title");
        info.description = fields.get("description");
        info.host = fields.get("host");
        info.hostNode = fields.get("hostNode");
        String createdAt = fields.get("createdAt");
        if (createdAt != null) {
            try {
                info.createdAt = new Date(Long.parseLong(createdAt));
            } catch (NumberFormatException ignored) {
            }
        }
        if (info.id == null) {
            info.id = roomId;
        }
        return info;
    }

    private static String objToString(Object o) {
        if (o == null) {
            return null;
        }
        // pipeline 直接拿回原始字节，普通 entries() 拿回反序列化后的字符串，两种都要兼容
        if (o instanceof byte[] bytes) {
            return new String(bytes, StandardCharsets.UTF_8);
        }
        return String.valueOf(o);
    }

    /** 主播心跳续期：重置房间 TTL；key 已不存在（被超时清理）时从本地缓存重建 */
    private void renewRoomTtl(String roomId) {
        String key = roomRedisKey(roomId);
        if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(key))) {
            stringRedisTemplate.expire(key, ROOM_TTL_SECONDS, TimeUnit.SECONDS);
            // 平滑升级：存量房间可能还没有索引项，续期时幂等补登记，避免升级后列表缺房间
            RoomInfo local = roomInfos.get(roomId);
            long score = local != null && local.createdAt != null
                    ? local.createdAt.getTime() : System.currentTimeMillis();
            stringRedisTemplate.opsForZSet().add(ROOM_INDEX_KEY, roomId, score);
        } else {
            RoomInfo roomInfo = roomInfos.get(roomId);
            if (roomInfo != null) {
                saveRoomToRedis(roomId, roomInfo);
            }
        }
    }

    /** 列出 Redis 中所有房间元数据（跨节点一致的权威视图），观众数为各节点汇总值 */
    List<Map<String, Object>> listRoomsFromRedis() {
        List<Map<String, Object>> result = new ArrayList<>();
        List<String> roomIds = loadRoomIdsFromIndex();
        if (roomIds.isEmpty()) {
            return result;
        }
        Map<String, Integer> viewerTotals = viewerCounter.totals(roomIds);
        // 一次 pipeline 取回全部房间元数据，替代逐房间 HGETALL
        Map<String, RoomInfo> loaded = loadRoomsFromRedis(stringRedisTemplate, roomIds);

        // 元数据已被 TTL 清理（Hash 不存在）的 roomId 视为幽灵项，顺手从索引移除
        List<String> staleRoomIds = new ArrayList<>();
        for (String roomId : roomIds) {
            if (!loaded.containsKey(roomId)) {
                staleRoomIds.add(roomId);
            }
        }
        if (!staleRoomIds.isEmpty()) {
            try {
                stringRedisTemplate.opsForZSet().remove(ROOM_INDEX_KEY, staleRoomIds.toArray());
            } catch (Exception e) {
                log.warn("清理直播房间索引失败: count={}, error={}", staleRoomIds.size(), e.getMessage());
            }
        }

        // 主播昵称批量回源一次，避免逐房间查库；顺带预热本地昵称缓存
        Map<String, String> hostNicknames = loadHostNicknames(loaded);

        for (String roomId : roomIds) {
            RoomInfo info = loaded.get(roomId);
            if (info == null) continue;
            info.viewers = viewerTotals.getOrDefault(roomId, 0);
            Map<String, Object> roomMap = info.toMap();
            // 主播展示名：昵称优先，账户号仍用于房间归属与信令路由
            roomMap.put("hostNickname", hostNicknames.getOrDefault(info.host, info.host));
            result.add(roomMap);
        }
        return result;
    }

    /** 从 ZSET 索引取房间号（按创建时间升序），替代 SCAN 全库遍历 */
    private List<String> loadRoomIdsFromIndex() {
        try {
            Set<String> ids = stringRedisTemplate.opsForZSet().range(ROOM_INDEX_KEY, 0, -1);
            return ids == null ? new ArrayList<>() : new ArrayList<>(ids);
        } catch (Exception e) {
            log.warn("读取直播房间索引失败: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    /** 批量取主播展示名：一次 findByUsernameIn，并预热 NicknameService 本地缓存 */
    private Map<String, String> loadHostNicknames(Map<String, RoomInfo> rooms) {
        Set<String> hosts = new HashSet<>();
        for (RoomInfo info : rooms.values()) {
            if (info.host != null && !info.host.isBlank()) {
                hosts.add(info.host);
            }
        }
        if (hosts.isEmpty()) {
            return new HashMap<>();
        }
        Map<String, String> nicknames = new HashMap<>();
        try {
            for (User user : userRepository.findByUsernameIn(new ArrayList<>(hosts))) {
                String displayName = user.getDisplayName();
                String nickname = displayName == null || displayName.isBlank()
                        ? user.getUsername() : displayName;
                nicknames.put(user.getUsername(), nickname);
                nicknameService.put(user.getUsername(), nickname);
            }
        } catch (Exception e) {
            log.warn("批量读取主播昵称失败: count={}, error={}", hosts.size(), e.getMessage());
        }
        return nicknames;
    }

    /** 删除房间元数据与索引（房间关闭时清理，避免索引留下幽灵项） */
    private void deleteRoomFromRedis(String roomId) {
        stringRedisTemplate.delete(roomRedisKey(roomId));
        stringRedisTemplate.opsForZSet().remove(ROOM_INDEX_KEY, roomId);
    }

    /**
     * SFU 上报「房间的媒体面已经没了」（worker 崩溃 / Router 被销毁）：把业务状态一起收敛。
     *
     * <p>旧实现只把这条消息当成 sfu_event 转给浏览器，liveRooms、Redis 元数据、观众计数
     * 全都停在「直播中」，表现为房间列表还在、点进去黑屏，且主播不重新推流就永远不恢复。</p>
     *
     * <p>做法：主播在本节点就完整结束房间（等价于主播主动关播）；主播在其他节点时
     * 只清理本节点观众与合批缓冲，Redis 元数据由归属节点负责，避免跨节点互相删数据。</p>
     */
    private void handleSfuStreamEnded(String roomId, JsonNode data) {
        if (roomId == null || roomId.isEmpty()) return;
        String reason = data != null ? data.path("reason").asText("") : "";
        // worker 崩溃时房间内每个用户一条事件，同房间只处理一次
        if (!sfuEndedRooms.add(roomId)) return;
        try {
            ROOM_CLEANER.execute(() -> {
                try {
                    boolean known = liveRooms.containsKey(roomId)
                            || audiences.containsKey(roomId)
                            || roomInfos.containsKey(roomId);
                    if (!known) return;

                    RoomInfo info = roomInfos.get(roomId);
                    String hostNode = info != null ? info.hostNode : null;
                    if (hostNode == null) {
                        RoomInfo persisted = loadRoomFromRedis(roomId);
                        hostNode = persisted != null ? persisted.hostNode : null;
                    }
                    log.warn("SFU 媒体面已失效，收敛直播房间: room={}, reason={}, hostNode={}",
                            roomId, reason, hostNode);
                    if (hostNode == null || hostNode.equals(nodeIdentity.getNodeId())) {
                        endRoomIfHost(roomId, null);
                    } else {
                        dropLocalViewers(roomId);
                    }
                } catch (Exception e) {
                    log.warn("处理 SFU 房间失效事件失败: room={}, error={}", roomId, e.getMessage());
                } finally {
                    sfuEndedRooms.remove(roomId);
                }
            });
        } catch (Exception e) {
            sfuEndedRooms.remove(roomId);
            log.warn("投递 SFU 房间失效任务失败: room={}, error={}", roomId, e.getMessage());
        }
    }

    /** 主播不在本节点时，仅清理本节点观众与合批缓冲，并通知其直播已结束 */
    private void dropLocalViewers(String roomId) {
        Set<WebSocketSession> sessions = roomSessions.remove(roomId);
        Map<String, WebSocketSession> localAudience = audiences.remove(roomId);
        if (localAudience != null) {
            localAudience.values().forEach(sessionToRoom::remove);
        }
        roomInfos.remove(roomId);
        if (sessions != null) {
            for (WebSocketSession audience : sessions) {
                sessionToRoom.remove(audience);
                fanoutEngine.unregister(audience.getId(), chatChannel(roomId));
                fanoutEngine.unregister(audience.getId(), danmakuChannel(roomId));
                sendJson(audience, "{\"type\":\"stream_ended\"}");
                closeQuietly(audience);
            }
        }
        danmakuBatcher.removeRoom(roomId);
        chatBatcher.removeRoom(roomId);
    }

    // ==================== SFU 媒体信令透传 ====================
    // 浏览器 -> Spring（透传） -> sfu-server -> Spring（响应匹配） -> 浏览器
    // 前端消息格式：{ type: "sfu_xxx", roomId, requestId, payload }
    // 响应格式：    { type: "sfu_response", requestId, ok: true|false, data|error }

    private void handleSfuSignal(WebSocketSession session, LiveStreamMessage msg) throws IOException {
        String roomId = sessionToRoom.get(session);
        if (roomId == null) {
            sendError(session, "您不在任何房间中");
            return;
        }
        String username = sessionToUser.get(session);
        if (username == null) {
            sendError(session, "无法识别用户身份");
            return;
        }

        String sfuType = msg.getType().substring("sfu_".length());
        // 管理类指令（close_room 等）不属于用户信令，必须在透传前拦截：
        // sfu-server 侧另有 admin 信封校验，这里是纵深防御的第二道闸门
        if (!ALLOWED_SFU_TYPES.contains(sfuType)) {
            sendSfuResponse(session, msg.getRequestId(), false, null, "不允许的 SFU 信令类型: " + sfuType);
            return;
        }
        // payload 与 data 两种承载字段：优先取 payload
        Object payload = msg.getPayload() != null ? msg.getPayload() : msg.getData();

        sfuInternalClient.request(roomId, username, session.getId(), sfuType, payload).whenComplete((data, ex) -> {
            if (ex == null) {
                sendSfuResponse(session, msg.getRequestId(), true, data, null);
            } else {
                sendSfuResponse(session, msg.getRequestId(), false, null, ex.getMessage());
            }
        });
    }

    private void sendSfuResponse(WebSocketSession session, String requestId, boolean ok, Object data, String error) {
        if (session == null || !session.isOpen()) return;
        try {
            Map<String, Object> response = new HashMap<>();
            response.put("type", "sfu_response");
            response.put("requestId", requestId);
            response.put("ok", ok);
            if (ok) {
                response.put("data", data);
            } else {
                response.put("error", error);
            }
            safeSendMessage(session, new TextMessage(STATIC_MAPPER.writeValueAsString(response)));
        } catch (IOException ignored) {
        }
    }

    /** 按房间 + 用户名查找浏览器 session（主播或观众） */
    private WebSocketSession findSessionInRoom(String roomId, String username) {
        WebSocketSession hostSession = liveRooms.get(roomId);
        if (hostSession != null && username != null && username.equals(sessionToUser.get(hostSession))) {
            return hostSession;
        }
        Map<String, WebSocketSession> roomAudiences = audiences.get(roomId);
        if (roomAudiences == null) return null;
        return roomAudiences.get(username);
    }

    private void sendError(WebSocketSession session, String message) throws IOException {
        LiveStreamMessage errorMsg = new LiveStreamMessage();
        errorMsg.setType("error");
        errorMsg.setMessage(message);
        sendJson(session, errorMsg.toJson());
    }
}
