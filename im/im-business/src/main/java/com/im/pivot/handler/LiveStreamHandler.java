package com.im.pivot.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.client.SfuInternalClient;
import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.model.LiveStreamMessage;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.SensitiveWordService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 直播 WebSocket 信令处理器
 * 负责直播的聊天、消息转发、断开连接等
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class LiveStreamHandler extends TextWebSocketHandler implements WsChannelMonitor {
    private static final ObjectMapper STATIC_MAPPER = new ObjectMapper();
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    private final StringRedisTemplate stringRedisTemplate;
    private final SfuInternalClient sfuInternalClient;
    private final WorldFanoutEngine fanoutEngine;
    private final SensitiveWordService sensitiveWordService;
    private final NicknameService nicknameService;

    private static String roomChannel(String roomId) {
        return "live:" + roomId;
    }

    /** 房间元数据 Redis Key 前缀：live:room:{roomId} */
    private static final String ROOM_KEY_PREFIX = "live:room:";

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
     * 房间 TTL 续期间隔（秒）。需明显小于 ROOM_TTL_SECONDS，给 Redis 抖动和调度延迟留余量。
     */
    private static final long ROOM_RENEW_INTERVAL_SECONDS = 60L;

    @PreDestroy
    public void shutdownRoomCleaner() {
        ROOM_CLEANER.shutdownNow();
        ROOM_TTL_RENEWER.shutdownNow();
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

    /** 遍历本节点持有主播 session 的活跃房间，逐个续期 Redis TTL */
    private void renewActiveRoomTtls() {
        try {
            for (String roomId : liveRooms.keySet()) {
                WebSocketSession host = liveRooms.get(roomId);
                if (host != null && host.isOpen()) {
                    renewRoomTtl(roomId);
                }
            }
        } catch (Exception e) {
            // 单次续期失败不影响下一轮，Redis 短暂不可用时 TTL 尚有 10 分钟余量
            log.warn("直播房间 TTL 续期异常: {}", e.getMessage());
        }
    }

    /**
     * 注册直播消息处理函数
     */
    @PostConstruct
    public void registerCrossNodeHandler() {
        // 注册 SFU Node 主动事件路由：把 new_producer / stream_ended 等按房间内用户回发到其浏览器 session
        sfuInternalClient.setEventConsumer((roomId, username, type, data) -> {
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

        redisMessageSubscriber.registerHandler("live_stream", (msg, raw) -> {
            String targetGroup = msg.getTargetGroup();
            String payload = msg.getMessagePayload();
            if (targetGroup == null || payload == null) return;
            // 只入队，不在 Redis 订阅线程里遍历观众、写 socket
            fanoutEngine.broadcast(roomChannel(targetGroup), payload);
        });
    }

    // 房间信息类
    private static class RoomInfo {
        String id;
        String title;
        String description;
        String host;
        int viewers;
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

    // 存储所有直播房间: roomId -> 主播session
    private final ConcurrentMap<String, WebSocketSession> liveRooms = new ConcurrentHashMap<>();

    // 存储所有观众: roomId -> 观众session列表
    private final ConcurrentMap<String, Map<String, WebSocketSession>> audiences = new ConcurrentHashMap<>();

    // 存储房间信息
    private final ConcurrentMap<String, RoomInfo> roomInfos = new ConcurrentHashMap<>();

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

        // 先退订房间频道，避免连接关闭后仍被扇出投递
        fanoutEngine.unregister(session.getId(), roomChannel(roomId));

        // 如果是主播断开
        if (liveRooms.get(roomId) != null && liveRooms.get(roomId).equals(session)) {
            // 延迟 5 秒再清理房间（给重连留时间），任务在共享调度器上排队执行
            ROOM_CLEANER.schedule(() -> {
                // 再次检查主播是否真的没有重连
                if (liveRooms.get(roomId) != null && liveRooms.get(roomId).equals(session)) {
                    try {
                        endRoom(roomId); // 彻底清理房间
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

        // 构造广播消息
        LiveStreamMessage broadcastMsg = new LiveStreamMessage();
        broadcastMsg.setType("chat_message");
        broadcastMsg.setRoomId(roomId);
        broadcastMsg.setUsername(username);
        broadcastMsg.setNickname(nicknameService.of(username));
        broadcastMsg.setMessage(filteredMessage);

        // 关键修改：正确设置isHost字段
        boolean isHost = liveRooms.get(roomId) != null && liveRooms.get(roomId).equals(session);
        broadcastMsg.setIsHost(isHost);

        // 广播给房间内所有用户
        broadcastToRoom(roomId, broadcastMsg);
    }

    // 添加广播方法
    private void broadcastToRoom(String roomId, LiveStreamMessage message) throws IOException {
        String messageJson = message.toJson();

        // 本地广播：主播和观众都注册在 live:{roomId} 频道，由扇出引擎异步发送
        fanoutEngine.broadcast(roomChannel(roomId), messageJson);
        // 跨节点广播
        redisMessagePublisher.publishToGroup("live_stream", roomId, messageJson);
    }

    private void handleCreateRoom(WebSocketSession session, LiveStreamMessage msg) throws IOException {
        String roomId = msg.getRoomId();
        String username = sessionToUser.get(session);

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

        // 创建房间：优先从 Redis 恢复元数据（服务重启后主播重连，标题/描述/创建时间不丢）
        RoomInfo roomInfo = loadRoomFromRedis(roomId);
        if (roomInfo == null) {
            roomInfo = new RoomInfo();
            roomInfo.id = roomId;
            roomInfo.title = msg.getTitle();
            roomInfo.description = msg.getDescription();
            roomInfo.viewers = 0;
            roomInfo.createdAt = new Date();
        } else {
            roomInfo.viewers = 0; // 观众计数随新会话重置，后续加入会重新累计
        }
        roomInfo.host = username;

        // 更新房间数据
        liveRooms.put(roomId, session);
        SessionRegistry.get().setRole(channel(), session.getId(), "host");
        audiences.put(roomId, new ConcurrentHashMap<>());
        roomInfos.put(roomId, roomInfo);
        sessionToRoom.put(session, roomId);
        fanoutEngine.register(session, roomChannel(roomId));
        // 元数据写入 Redis 并设置 TTL，主播心跳持续续期
        saveRoomToRedis(roomId, roomInfo);

        // 返回成功响应
        safeSendMessage(session, new TextMessage("{\"type\":\"room_created\"}"));
    }

    private void handleJoinRoom(WebSocketSession session, LiveStreamMessage msg) throws IOException {
        String roomId = msg.getRoomId();
        String username = sessionToUser.get(session);

        if (!liveRooms.containsKey(roomId)) {
            sendError(session, "房间不存在");
            return;
        }

        // 如果是主播自己加入，直接返回
        if (liveRooms.get(roomId).equals(session)) {
            return;
        }

        // 观众切换房间时先退出旧房间，避免同时订阅两个房间频道
        String currentRoom = sessionToRoom.get(session);
        if (currentRoom != null && !currentRoom.equals(roomId)) {
            if (session.equals(liveRooms.get(currentRoom))) {
                sendError(session, "主播不能加入其他直播间");
                return;
            }
            handleLeaveRoom(session);
        }

        // 添加到观众列表
        audiences.get(roomId).put(username, session);
        SessionRegistry.get().setRole(channel(), session.getId(), "audience");
        sessionToRoom.put(session, roomId);
        fanoutEngine.register(session, roomChannel(roomId));

        // 更新观众数量
        RoomInfo roomInfo = roomInfos.get(roomId);
        if (roomInfo != null) {
            roomInfo.viewers = audiences.get(roomId).size();
            broadcastViewerCount(roomId);  // 广播人数更新
        }

        // 通知主播有新观众加入
        WebSocketSession hostSession = liveRooms.get(roomId);
        if (hostSession != null && hostSession.isOpen()) {
            LiveStreamMessage notification = new LiveStreamMessage();
            notification.setType("audience_joined");
            notification.setUsername(username);
            notification.setNickname(nicknameService.of(username));
            sendJson(hostSession, notification.toJson());
        }

        // 返回成功加入消息
        LiveStreamMessage response = new LiveStreamMessage();
        response.setType("joined_room");
        response.setRoomId(roomId);
        response.setTitle(roomInfo != null ? roomInfo.title : "");
        response.setDescription(roomInfo != null ? roomInfo.description : "");
        response.setHost(roomInfo != null ? roomInfo.host : "");
        response.setViewers(roomInfo != null ? roomInfo.viewers : 0);  // 添加观众人数
        sendJson(session, response.toJson());
    }

    private void handleGetLiveRooms(WebSocketSession session) throws IOException {
        // 房间列表以 Redis 为权威（跨节点一致），观众数合并本地实时计数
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
        RoomInfo roomInfo = roomInfos.get(roomId);

        if (roomInfo != null) {
            LiveStreamMessage response = new LiveStreamMessage();
            response.setType("viewer_count");
            response.setCount(roomInfo.viewers);
            sendJson(session, response.toJson());
        }
    }
    private void broadcastViewerCount(String roomId) throws IOException {
        RoomInfo roomInfo = roomInfos.get(roomId);
        if (roomInfo == null) return;

        LiveStreamMessage countMsg = new LiveStreamMessage();
        countMsg.setType("viewer_count");
        countMsg.setCount(roomInfo.viewers);

        // 主播和观众都在 live:{roomId} 频道，由扇出引擎异步发送
        fanoutEngine.broadcast(roomChannel(roomId), countMsg.toJson());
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
        String roomId = sessionToRoom.get(session);
        if (roomId == null) return;

        // 退订房间频道，避免离开后仍被扇出投递
        fanoutEngine.unregister(session.getId(), roomChannel(roomId));

        // 如果是主播离开，关闭整个房间
        if (liveRooms.get(roomId) != null && liveRooms.get(roomId).equals(session)) {
            endRoom(roomId);
        }
        // 如果是观众离开
        else {
            String username = sessionToUser.get(session);
            // 通知 sfu-server 清理该用户的媒体资源（producer/consumer/transport）
            sfuInternalClient.leaveRoom(roomId, username);
            Map<String, WebSocketSession> roomAudiences = audiences.get(roomId);
            if (roomAudiences != null) {
                roomAudiences.remove(username);

                // 更新观众数量
                RoomInfo roomInfo = roomInfos.get(roomId);
                if (roomInfo != null) {
                    roomInfo.viewers = roomAudiences.size();
                }

                // 通知主播有观众离开
                WebSocketSession hostSession = liveRooms.get(roomId);
                if (hostSession != null && hostSession.isOpen()) {
                    LiveStreamMessage notification = new LiveStreamMessage();
                    notification.setType("audience_left");
                    notification.setUsername(username);
                    notification.setNickname(nicknameService.of(username));
                    sendJson(hostSession, notification.toJson());
                }

                // 广播更新后的观众人数
                broadcastViewerCount(roomId);
            }
        }

        sessionToRoom.remove(session);
    }

    private void handleEndStream(WebSocketSession session) throws IOException {
        String roomId = sessionToRoom.get(session);
        if (roomId == null) return;

        // 只有主播可以结束直播
        if (liveRooms.get(roomId) != null && liveRooms.get(roomId).equals(session)) {
            endRoom(roomId);
        }
    }

    private void endRoom(String roomId) throws IOException {
        WebSocketSession hostSession;
        Map<String, WebSocketSession> roomAudiences;
        synchronized (liveRooms) { // 加锁防止并发问题
            // 先从所有映射中摘除房间（此时调用方 afterConnectionClosed 看到映射已空即直接返回，
            // 不会再次触发 endRoom / 向已关闭 session 发消息）
            roomAudiences = audiences.remove(roomId);
            hostSession = liveRooms.remove(roomId);
            roomInfos.remove(roomId);
            if (hostSession != null) {
                sessionToRoom.remove(hostSession);
            }
            if (roomAudiences != null) {
                for (WebSocketSession audience : roomAudiences.values()) {
                    sessionToRoom.remove(audience);
                }
            }
            // 通知 sfu-server 销毁该房间的媒体链路
            sfuInternalClient.closeRoom(roomId);
            // 删除 Redis 元数据，保证房间列表不出现该房间
            deleteRoomFromRedis(roomId);
        }

        // 通知所有观众直播结束并关闭连接
        if (roomAudiences != null) {
            for (WebSocketSession audience : roomAudiences.values()) {
                fanoutEngine.unregister(audience.getId(), roomChannel(roomId));
                sendJson(audience, "{\"type\":\"stream_ended\"}");
                closeQuietly(audience);
            }
        }

        // 关闭主播会话
        if (hostSession != null) {
            fanoutEngine.unregister(hostSession.getId(), roomChannel(roomId));
        }
        closeQuietly(hostSession);
    }

    // ==================== 房间元数据 Redis 持久化 ====================
    // 设计：Redis 是房间元数据的权威存储（HSET 字段级 + TTL），
    //       roomInfos 仅作本地热点缓存；WebSocketSession 路由必须留在本地。
    //       viewers 属高频实时计数，不入 Redis，恢复时以本地内存为准。

    private String roomRedisKey(String roomId) {
        return ROOM_KEY_PREFIX + roomId;
    }

    /** 房间元数据写入 Redis（Hash 字段级）并设置 TTL */
    private void saveRoomToRedis(String roomId, RoomInfo roomInfo) {
        Map<String, String> fields = new HashMap<>();
        if (roomInfo.id != null) fields.put("id", roomInfo.id);
        if (roomInfo.title != null) fields.put("title", roomInfo.title);
        if (roomInfo.description != null) fields.put("description", roomInfo.description);
        if (roomInfo.host != null) fields.put("host", roomInfo.host);
        if (roomInfo.createdAt != null) fields.put("createdAt", String.valueOf(roomInfo.createdAt.getTime()));
        stringRedisTemplate.opsForHash().putAll(roomRedisKey(roomId), fields);
        stringRedisTemplate.expire(roomRedisKey(roomId), ROOM_TTL_SECONDS, TimeUnit.SECONDS);
    }

    /** 从 Redis 恢复房间元数据，不存在返回 null */
    private RoomInfo loadRoomFromRedis(String roomId) {
        Map<Object, Object> fields = stringRedisTemplate.opsForHash().entries(roomRedisKey(roomId));
        if (fields.isEmpty()) return null;
        RoomInfo info = new RoomInfo();
        info.id = objToString(fields.get("id"));
        info.title = objToString(fields.get("title"));
        info.description = objToString(fields.get("description"));
        info.host = objToString(fields.get("host"));
        String createdAt = objToString(fields.get("createdAt"));
        if (createdAt != null) {
            try {
                info.createdAt = new Date(Long.parseLong(createdAt));
            } catch (NumberFormatException ignored) {
            }
        }
        return info;
    }

    private String objToString(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    /** 主播心跳续期：重置房间 TTL；key 已不存在（被超时清理）时从本地缓存重建 */
    private void renewRoomTtl(String roomId) {
        String key = roomRedisKey(roomId);
        if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(key))) {
            stringRedisTemplate.expire(key, ROOM_TTL_SECONDS, TimeUnit.SECONDS);
        } else {
            RoomInfo roomInfo = roomInfos.get(roomId);
            if (roomInfo != null) {
                saveRoomToRedis(roomId, roomInfo);
            }
        }
    }

    /** 列出 Redis 中所有房间元数据（跨节点一致的权威视图），观众数合并本地实时计数 */
    private List<Map<String, Object>> listRoomsFromRedis() {
        List<Map<String, Object>> result = new ArrayList<>();
        Set<String> keys = stringRedisTemplate.keys(ROOM_KEY_PREFIX + "*");
        if (keys == null) return result;
        for (String key : keys) {
            String roomId = key.substring(ROOM_KEY_PREFIX.length());
            RoomInfo info = loadRoomFromRedis(roomId);
            if (info == null) continue;
            // viewers 以本地内存为实时口径，Redis 中不维护
            RoomInfo local = roomInfos.get(roomId);
            if (local != null) {
                info.viewers = local.viewers;
            }
            Map<String, Object> roomMap = info.toMap();
            // 主播展示名：昵称优先，账户号仍用于房间归属与信令路由
            roomMap.put("hostNickname", nicknameService.of(info.host));
            result.add(roomMap);
        }
        return result;
    }

    /** 删除房间元数据（房间关闭时清理） */
    private void deleteRoomFromRedis(String roomId) {
        stringRedisTemplate.delete(roomRedisKey(roomId));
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
        // payload 与 data 两种承载字段：优先取 payload
        Object payload = msg.getPayload() != null ? msg.getPayload() : msg.getData();

        sfuInternalClient.request(roomId, username, sfuType, payload).whenComplete((data, ex) -> {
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