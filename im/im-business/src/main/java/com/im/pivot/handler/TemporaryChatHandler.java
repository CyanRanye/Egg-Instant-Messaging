package com.im.pivot.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.model.*;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.SensitiveWordService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 临时聊天 WebSocket 信令处理器
 * <p>房间注册表以 Redis 为权威（跨节点一致），本进程只维护 session 映射：
 * <ul>
 *   <li>{@code lts:room:{name}} Hash — 房间元数据，key 存在即房间存在，带 TTL 兜底</li>
 *   <li>{@code lts:members:{name}} Set — 房间成员，SCARD 即在线人数</li>
 * </ul>
 * 早期实现把房间放在进程内 Map，导致 A 节点创建的房间在 B 节点用户 JOIN 时报「房间不存在」，
 * 且广播前会因本地 Map 无该房间而直接丢弃消息。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TemporaryChatHandler extends TextWebSocketHandler implements WsChannelMonitor {
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    private final SensitiveWordService sensitiveWordService;
    private final WorldFanoutEngine fanoutEngine;
    private final StringRedisTemplate stringRedisTemplate;

    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private final Map<String, String> sessionToRoomMap = new ConcurrentHashMap<>();
    private final Map<String, String> sessionToUsernameMap = new ConcurrentHashMap<>();
    /**
     * username → session 索引：点对点信令（语音 ICE 等）高频且只针对单个用户，
     * 不能每次都遍历 {@link #sessionToUsernameMap} 找目标连接。
     * 只覆盖本节点；跨节点仍走 Redis 转发。
     */
    private final Map<String, WebSocketSession> userSessions = new ConcurrentHashMap<>();

    private static final String LOBBY_CHANNEL = "lts:lobby";

    /** 房间元数据 Key 前缀，后缀即房间名 */
    private static final String ROOM_PREFIX = "lts:room:";
    /** 房间成员集合 Key 前缀，与 ROOM_PREFIX 区分以确保扫描房间时不会混入成员集合 */
    private static final String MEMBERS_PREFIX = "lts:members:";

    /** 单房间人数上限 */
    private static final int MAX_ROOM_USERS = 26;

    /**
     * 房间存活 TTL（秒）。由定时任务按本节点活跃房间续期，最后一人离开时立即删除；
     * 节点崩溃导致成员残留时由 TTL 兜底清理，避免幽灵房间长期占位。
     * 取 30 分钟而非更长：残留成员会让重连用户收到「用户名已存在」，需要尽快自愈。
     */
    private static final long ROOM_TTL_SECONDS = 1800L;

    /** 房间 TTL 续期间隔（秒），需明显小于 ROOM_TTL_SECONDS */
    private static final long ROOM_RENEW_INTERVAL_SECONDS = 60L;

    private static final ScheduledExecutorService ROOM_TTL_RENEWER =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "lts-room-ttl-renewer");
                t.setDaemon(true);
                return t;
            });

    /** 建房：返回 1 成功 / 0 房间已存在 */
    private static final DefaultRedisScript<Long> CREATE_ROOM = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 1 then return 0 end
            redis.call('HSET', KEYS[1], 'name', ARGV[1], 'createdAt', ARGV[2])
            redis.call('EXPIRE', KEYS[1], ARGV[3])
            return 1
            """, Long.class);

    /** 入房：返回 1 成功 / -1 房间不存在 / -2 用户名已占用 / -3 房间已满 */
    private static final DefaultRedisScript<Long> JOIN_ROOM = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 0 then return -1 end
            if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then return -2 end
            if redis.call('SCARD', KEYS[2]) >= tonumber(ARGV[2]) then return -3 end
            redis.call('SADD', KEYS[2], ARGV[1])
            redis.call('EXPIRE', KEYS[1], ARGV[3])
            redis.call('EXPIRE', KEYS[2], ARGV[3])
            return 1
            """, Long.class);

    /** 退房：移除成员，房间空则连同元数据一起删除；返回剩余人数 */
    private static final DefaultRedisScript<Long> LEAVE_ROOM = new DefaultRedisScript<>("""
            redis.call('SREM', KEYS[2], ARGV[1])
            local remaining = redis.call('SCARD', KEYS[2])
            if remaining == 0 then
              redis.call('DEL', KEYS[1])
              redis.call('DEL', KEYS[2])
            end
            return remaining
            """, Long.class);

    /** 改名：在成员集合内原地替换 */
    private static final DefaultRedisScript<Long> CHANGE_USERNAME = new DefaultRedisScript<>("""
            redis.call('SREM', KEYS[1], ARGV[1])
            redis.call('SADD', KEYS[1], ARGV[2])
            return 1
            """, Long.class);

    private static String roomKey(String roomName) {
        return ROOM_PREFIX + roomName;
    }

    private static String membersKey(String roomName) {
        return MEMBERS_PREFIX + roomName;
    }

    /** 扇出引擎的内存频道名。与 Redis key 前缀刻意区分，避免被误当作持久化键使用 */
    private static String roomChannel(String roomName) {
        return "lts:chan:" + roomName;
    }

    /**
     * 启动房间 TTL 续期任务。
     * <p>房间元数据若只在进出房时续期，用户静坐超过 TTL 后房间会凭空消失，
     * 因此按本节点持有的活跃房间定时续期。元数据已过期但本节点仍有成员时就地重建，
     * 保证「人还在房里」与「房间存在」始终一致。
     */
    @PostConstruct
    public void startRoomTtlRenewer() {
        ROOM_TTL_RENEWER.scheduleWithFixedDelay(
                this::renewActiveRooms,
                ROOM_RENEW_INTERVAL_SECONDS,
                ROOM_RENEW_INTERVAL_SECONDS,
                TimeUnit.SECONDS);
    }

    @PreDestroy
    public void shutdownRoomTtlRenewer() {
        ROOM_TTL_RENEWER.shutdownNow();
    }

    /**
     * 遍历本节点存在成员的房间批量续期：每个房间 2 条 EXPIRE 合并进 1 次 pipeline，
     * 往返数与房间数无关；EXPIRE 返回 0 说明元数据已被 TTL 清理，进入重建分支。
     */
    void renewActiveRooms() {
        Set<String> activeRooms = new HashSet<>(sessionToRoomMap.values());
        if (activeRooms.isEmpty()) {
            return;
        }
        List<String> roomNames = new ArrayList<>(activeRooms);

        List<Object> expireResults;
        try {
            expireResults = stringRedisTemplate.executePipelined(
                    (RedisCallback<Object>) connection -> {
                        for (String roomName : roomNames) {
                            connection.keyCommands().expire(
                                    roomKey(roomName).getBytes(StandardCharsets.UTF_8), ROOM_TTL_SECONDS);
                            connection.keyCommands().expire(
                                    membersKey(roomName).getBytes(StandardCharsets.UTF_8), ROOM_TTL_SECONDS);
                        }
                        return null;
                    });
        } catch (Exception e) {
            // pipeline 失败只记日志，下个周期重试，不让单个房间失败阻断整轮
            log.warn("临时聊天室 TTL 续期 pipeline 失败: count={}, error={}", roomNames.size(), e.getMessage());
            return;
        }

        for (int i = 0; i < roomNames.size(); i++) {
            // 结果按提交顺序返回：偶数位是房间元数据 EXPIRE，奇数位是成员集合 EXPIRE
            Object roomExpireResult = i * 2 < expireResults.size() ? expireResults.get(i * 2) : null;
            if (!expireSuccess(roomExpireResult)) {
                rebuildRoom(roomNames.get(i));
            }
        }
    }

    /** EXPIRE 的 pipeline 结果可能是 Long(1/0) 或反序列化后的 Boolean */
    private static boolean expireSuccess(Object raw) {
        if (raw instanceof Boolean bool) {
            return bool;
        }
        if (raw instanceof Number number) {
            return number.longValue() > 0;
        }
        return false;
    }

    /** 元数据已被 TTL 清理，但本节点仍有成员：用 CREATE_ROOM 重建并把本节点成员补回 */
    private void rebuildRoom(String roomName) {
        try {
            stringRedisTemplate.execute(
                    CREATE_ROOM,
                    List.of(roomKey(roomName)),
                    roomName,
                    String.valueOf(System.currentTimeMillis()),
                    String.valueOf(ROOM_TTL_SECONDS));
            for (Map.Entry<String, String> entry : sessionToRoomMap.entrySet()) {
                if (!roomName.equals(entry.getValue())) continue;
                String username = sessionToUsernameMap.get(entry.getKey());
                if (username != null) {
                    stringRedisTemplate.opsForSet().add(membersKey(roomName), username);
                }
            }
            stringRedisTemplate.expire(membersKey(roomName), ROOM_TTL_SECONDS, TimeUnit.SECONDS);
            log.info("临时聊天室 {} 元数据已过期，按本节点在线成员重建", roomName);
        } catch (Exception e) {
            log.warn("临时聊天室 {} 重建失败: {}", roomName, e.getMessage());
        }
    }

    @PostConstruct
    public void registerCrossNodeHandler() {
        redisMessageSubscriber.registerHandler("temporary_chat", (msg, raw) -> {
            String payload = msg.getMessagePayload();
            if (payload == null) return;

            String targetGroup = msg.getTargetGroup();
            if (targetGroup != null) {
                // 房间广播：只入队，不在 Redis 订阅线程里遍历全部 session、写 socket
                fanoutEngine.broadcast(roomChannel(targetGroup), payload);
                return;
            }

            // 点对点转发（语音信令等）：按 username 索引 O(1) 定位本节点目标连接
            String targetUser = msg.getTargetUser();
            if (targetUser == null) return;
            WebSocketSession targetSession = userSessions.get(targetUser);
            if (targetSession != null && targetSession.isOpen()) {
                fanoutEngine.sendTo(targetSession, new TextMessage(payload));
            }
        });
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        SessionRegistry.get().register(channel(), session);
        // 所有 lts 连接都订阅 lobby，用于接收房间列表更新
        fanoutEngine.register(session, LOBBY_CHANNEL);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        try {
            // 只解析一次 JSON 树，后续各分支用 treeToValue 复用同一棵树，避免二次解析原始字符串
            JsonNode rootNode = objectMapper.readTree(message.getPayload());
            String type = rootNode.path("type").asText();

            switch (type) {
                case "VOICE_READY":
                    handleVoiceReady(session, objectMapper.treeToValue(rootNode, VoiceReadyMessage.class));
                    break;
                case "VOICE_OFFER":
                    handleVoiceOffer(session, objectMapper.treeToValue(rootNode, VoiceOfferMessage.class));
                    break;
                case "VOICE_ANSWER":
                    handleVoiceAnswer(session, objectMapper.treeToValue(rootNode, VoiceAnswerMessage.class));
                    break;
                case "VOICE_ICE_CANDIDATE":
                    handleVoiceIceCandidate(session, objectMapper.treeToValue(rootNode, VoiceIceCandidateMessage.class));
                    break;
                case "CREATE_ROOM":
                    handleCreateRoom(session, objectMapper.treeToValue(rootNode, CreateRoomMessage.class));
                    break;
                case "JOIN_ROOM":
                    handleJoinRoom(session, objectMapper.treeToValue(rootNode, JoinRoomMessage.class));
                    break;
                case "CHANGE_USERNAME":
                    handleChangeUsername(session, objectMapper.treeToValue(rootNode, ChangeUsernameMessage.class));
                    break;
                case "SEND_MESSAGE":
                    handleSendMessage(session, objectMapper.treeToValue(rootNode, ChatMessage.class));
                    break;
                case "LEAVE_ROOM":
                    handleLeaveRoom(session);
                    break;
                case "LIST_ROOMS":
                    handleListRooms(session);
                    break;
                case "TYPING":
                case "KEEPALIVE":
                    break;
                default:
                    throw new IllegalArgumentException();
            }
        } catch (Exception e) {
            sendError(session, e.getMessage());
        }
    }

    private void handleCreateRoom(WebSocketSession session, CreateRoomMessage message) throws IOException {
        String roomName = message.getRoomName();
        String username = message.getUsername();

        if (username == null || username.trim().isEmpty()) {
            throw new IllegalArgumentException("用户名不能为空");
        }
        if (roomName == null || roomName.trim().isEmpty()) {
            throw new IllegalArgumentException("房间名不能为空");
        }

        // 原子占位：多个节点同时创建同名房间时只有一个成功
        Long created = stringRedisTemplate.execute(
                CREATE_ROOM,
                List.of(roomKey(roomName)),
                roomName,
                String.valueOf(System.currentTimeMillis()),
                String.valueOf(ROOM_TTL_SECONDS));
        if (created == null || created == 0L) {
            throw new IllegalArgumentException("房间已存在");
        }

        joinRoom(session, roomName, username);
    }

    private void handleJoinRoom(WebSocketSession session, JoinRoomMessage message) throws IOException {
        String roomName = message.getRoomName();
        String username = message.getUsername();

        if (username == null || username.trim().isEmpty()) {
            throw new IllegalArgumentException("用户名不能为空");
        }
        if (roomName == null || roomName.trim().isEmpty()) {
            throw new IllegalArgumentException("房间名不能为空");
        }

        joinRoom(session, roomName, username);
    }

    /**
     * 入房：先在 Redis 内完成「存在性 / 重名 / 满员」三项校验并加入成员集合，
     * 成功后才改动本地会话映射，避免校验失败时用户已经丢了原房间。
     */
    private void joinRoom(WebSocketSession session, String roomName, String username) throws IOException {
        Long result = stringRedisTemplate.execute(
                JOIN_ROOM,
                List.of(roomKey(roomName), membersKey(roomName)),
                username,
                String.valueOf(MAX_ROOM_USERS),
                String.valueOf(ROOM_TTL_SECONDS));
        int code = result == null ? -1 : result.intValue();
        switch (code) {
            case -1 -> throw new IllegalArgumentException("房间不存在");
            case -2 -> throw new IllegalArgumentException("用户名已存在");
            case -3 -> throw new IllegalArgumentException("房间已满(最多" + MAX_ROOM_USERS + "人)");
            default -> {
                // 1 = 加入成功，继续下面的本地登记
            }
        }

        // 已成功加入新房间，此时再退出旧房间，切换失败不会导致用户无房可归
        String currentRoom = sessionToRoomMap.get(session.getId());
        if (currentRoom != null && !currentRoom.equals(roomName)) {
            handleLeaveRoom(session);
        }

        sessions.put(session.getId(), session);
        sessionToRoomMap.put(session.getId(), roomName);
        sessionToUsernameMap.put(session.getId(), username);
        userSessions.put(username, session);
        fanoutEngine.register(session, roomChannel(roomName));

        List<String> users = roomMembers(roomName);

        // 通知用户加入成功
        JoinSuccessMessage successMessage = new JoinSuccessMessage();
        successMessage.setRoomName(roomName);
        successMessage.setUsername(username);
        successMessage.setUsers(users);
        sendJson(session, successMessage);

        // 广播新用户加入
        UserJoinMessage joinMessage = new UserJoinMessage();
        joinMessage.setUsername(username);
        joinMessage.setUsers(users);
        broadcast(roomName, joinMessage);
    }

    private void handleChangeUsername(WebSocketSession session, ChangeUsernameMessage message) throws IOException {
        String newUsername = message.getNewUsername();
        String sessionId = session.getId();

        if (newUsername == null || newUsername.trim().isEmpty()) {
            throw new IllegalArgumentException("用户名不能为空");
        }

        String roomName = sessionToRoomMap.get(sessionId);
        if (roomName == null) {
            throw new IllegalArgumentException("你不在任何房间中");
        }

        // 成员表在 Redis 中，重名判断也必须在 Redis 内进行（同房间成员可能分布在多个节点）
        if (Boolean.TRUE.equals(stringRedisTemplate.opsForSet().isMember(membersKey(roomName), newUsername))) {
            throw new IllegalArgumentException("用户名已存在");
        }

        String oldUsername = sessionToUsernameMap.get(sessionId);
        stringRedisTemplate.execute(
                CHANGE_USERNAME,
                List.of(membersKey(roomName)),
                oldUsername,
                newUsername);
        sessionToUsernameMap.put(sessionId, newUsername);
        userSessions.remove(oldUsername, session);
        userSessions.put(newUsername, session);

        // 广播用户名变更
        UsernameChangeMessage changeMessage = new UsernameChangeMessage();
        changeMessage.setOldUsername(oldUsername);
        changeMessage.setNewUsername(newUsername);
        changeMessage.setUsers(roomMembers(roomName));
        broadcast(roomName, changeMessage);
    }

    private void handleSendMessage(WebSocketSession session, ChatMessage message) throws IOException {
        String sessionId = session.getId();
        String roomName = sessionToRoomMap.get(sessionId);

        if (roomName == null) {
            throw new IllegalArgumentException("你不在任何房间中");
        }

        String username = sessionToUsernameMap.get(sessionId);
        message.setUsername(username);
        // 敏感词过滤后再广播
        if (message.getContent() != null) {
            message.setContent(sensitiveWordService.filter(message.getContent()));
        }
        message.setTimestamp(System.currentTimeMillis());

        broadcast(roomName, message);
    }

    private void handleLeaveRoom(WebSocketSession session) throws IOException {
        String sessionId = session.getId();
        String roomName = sessionToRoomMap.get(sessionId);

        if (roomName == null) {
            return;
        }

        String username = sessionToUsernameMap.get(sessionId);
        if (username != null) {
            // 移除成员；房间里没有剩余成员时脚本会一并删除房间元数据
            stringRedisTemplate.execute(
                    LEAVE_ROOM,
                    List.of(roomKey(roomName), membersKey(roomName)),
                    username);

            // 广播用户离开（消息体携带跨节点的完整成员列表）
            UserLeaveMessage leaveMessage = new UserLeaveMessage();
            leaveMessage.setUsername(username);
            leaveMessage.setUsers(roomMembers(roomName));
            broadcast(roomName, leaveMessage);
        }

        // 清理会话数据
        if (username != null) {
            userSessions.remove(username, session);
        }
        fanoutEngine.unregister(sessionId, roomChannel(roomName));
        sessionToRoomMap.remove(sessionId);
        sessionToUsernameMap.remove(sessionId);
        sessions.remove(sessionId);

        // 无论房间是否被删除，都通知所有客户端更新房间列表
        notifyAllClientsAboutRoomList();
    }

    private void notifyAllClientsAboutRoomList() throws IOException {
        RoomListMessage roomListMessage = new RoomListMessage();
        roomListMessage.setRooms(listRoomInfos());

        // 广播给所有 lts 连接：lobby 频道，由扇出引擎异步发送
        fanoutEngine.broadcast(LOBBY_CHANNEL, objectMapper.writeValueAsString(roomListMessage));
    }

    private void handleListRooms(WebSocketSession session) throws IOException {
        RoomListMessage roomListMessage = new RoomListMessage();
        roomListMessage.setRooms(listRoomInfos());
        sendJson(session, roomListMessage);
    }

    /**
     * 从 Redis 读取全量房间列表（跨节点一致）。
     * 只扫描 ROOM_PREFIX，成员集合使用独立前缀，因此无需按后缀过滤。
     * <p>KEYS 是 O(N) 阻塞命令，退房/列表都会触发，房间一多会拖住整个 Redis，
     * 因此改用游标式 SCAN；成员数用 pipeline 一次批量取回，往返次数与房间数无关。
     */
    private List<RoomInfo> listRoomInfos() {
        List<RoomInfo> roomInfos = new ArrayList<>();
        List<String> roomNames = new ArrayList<>(scanRoomNames());
        if (roomNames.isEmpty()) {
            return roomInfos;
        }

        List<Object> scardResults = null;
        try {
            scardResults = stringRedisTemplate.executePipelined(
                    (RedisCallback<Object>) connection -> {
                        for (String roomName : roomNames) {
                            connection.setCommands().sCard(
                                    membersKey(roomName).getBytes(StandardCharsets.UTF_8));
                        }
                        return null;
                    });
        } catch (Exception e) {
            // 降级：pipeline 失败时列表仍可用，人数按 0 处理
            log.warn("批量读取临时聊天室人数失败: count={}, error={}", roomNames.size(), e.getMessage());
        }

        for (int i = 0; i < roomNames.size(); i++) {
            String roomName = roomNames.get(i);
            int userCount = 0;
            if (scardResults != null && i < scardResults.size()) {
                Object raw = scardResults.get(i);
                if (raw instanceof Number number) {
                    userCount = number.intValue();
                }
            }
            roomInfos.add(new RoomInfo(roomName, userCount, calculateRoomHeat(userCount)));
        }
        return roomInfos;
    }

    /**
     * 用 SCAN 游标收集房间名：只返回去掉 {@link #ROOM_PREFIX} 后的房间名，
     * 与 {@code lts:members:{roomName}} 的键结构保持一致。
     */
    private Set<String> scanRoomNames() {
        Set<String> names = new HashSet<>();
        try (Cursor<String> cursor = stringRedisTemplate.scan(
                ScanOptions.scanOptions().match(ROOM_PREFIX + "*").count(200).build())) {
            while (cursor.hasNext()) {
                String key = cursor.next();
                if (key.startsWith(ROOM_PREFIX)) {
                    names.add(key.substring(ROOM_PREFIX.length()));
                }
            }
        } catch (Exception e) {
            log.warn("扫描临时聊天室键失败: {}", e.getMessage());
        }
        return names;
    }

    /** 读取房间完整成员列表（跨节点） */
    private List<String> roomMembers(String roomName) {
        Set<String> members = stringRedisTemplate.opsForSet().members(membersKey(roomName));
        return members == null ? new ArrayList<>() : new ArrayList<>(members);
    }

    private int calculateRoomHeat(int userCount) {
        // 简单的热度计算，可以根据需要调整
        return userCount * 10;
    }

    /**
     * 房间内广播。
     * <p>刻意不校验房间是否仍然存在：最后一人离开时成员集合已清空、房间元数据已删除，
     * 但这条 leave 消息仍必须送达其他节点，否则对端客户端会残留幽灵成员。
     */
    private void broadcast(String roomName, Object message) throws IOException {
        String jsonMessage = objectMapper.writeValueAsString(message);
        // 本地广播：只投递给该房间频道的连接
        fanoutEngine.broadcast(roomChannel(roomName), jsonMessage);
        // 跨节点广播：发布到Redis，其他节点会广播给同一房间的本地用户
        redisMessagePublisher.publishToGroup("temporary_chat", roomName, jsonMessage);
    }

    private void sendError(WebSocketSession session, String errorMessage) throws IOException {
        ErrorMessage error = new ErrorMessage();
        error.setMessage(errorMessage);
        sendJson(session, error);
    }

    private void sendJson(WebSocketSession session, Object message) {
        try {
            fanoutEngine.sendTo(session, new TextMessage(objectMapper.writeValueAsString(message)));
        } catch (Exception ignored) {
            // 会话已关闭时交给连接关闭回调清理
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        SessionRegistry.get().unregister(channel(), session);
        try {
            handleLeaveRoom(session);
        } finally {
            // 确保会话从所有频道与用户名索引移除
            String username = sessionToUsernameMap.get(session.getId());
            if (username != null) {
                userSessions.remove(username, session);
            }
            fanoutEngine.unregisterAll(session.getId());
            sessions.remove(session.getId());
            sessionToRoomMap.remove(session.getId());
            sessionToUsernameMap.remove(session.getId());
        }
    }
    private void handleVoiceReady(WebSocketSession session, VoiceReadyMessage message) throws IOException {
        String sessionId = session.getId();
        String roomName = sessionToRoomMap.get(sessionId);
        String username = sessionToUsernameMap.get(sessionId);

        if (roomName == null || username == null) return;

        message.setUsername(username);
        broadcastToOthers(roomName, sessionId, message);
    }

    private void handleVoiceOffer(WebSocketSession session, VoiceOfferMessage message) throws IOException {
        String sessionId = session.getId();
        String username = sessionToUsernameMap.get(sessionId);

        if (username == null) return;

        message.setUsername(username);
        sendToUser(message.getTargetUserId(), message);
    }

    private void handleVoiceAnswer(WebSocketSession session, VoiceAnswerMessage message) throws IOException {
        String sessionId = session.getId();
        String username = sessionToUsernameMap.get(sessionId);

        if (username == null) return;

        message.setUsername(username);
        sendToUser(message.getTargetUserId(), message);
    }

    private void handleVoiceIceCandidate(WebSocketSession session, VoiceIceCandidateMessage message) throws IOException {
        String sessionId = session.getId();
        String username = sessionToUsernameMap.get(sessionId);

        if (username == null) return;

        message.setUsername(username);
        sendToUser(message.getTargetUserId(), message);
    }
    // 添加辅助方法
    private void broadcastToOthers(String roomName, String excludeSessionId, Object message) throws IOException {
        String jsonMessage = objectMapper.writeValueAsString(message);

        // 本地广播：投递给房间频道，排除发送者自己的 session
        fanoutEngine.broadcastExcept(roomChannel(roomName), jsonMessage, excludeSessionId);
        // 跨节点广播
        redisMessagePublisher.publishToGroup("temporary_chat", roomName, jsonMessage);
    }

    /**
     * 点对点投递：按 username 索引 O(1) 定位本节点连接，不再遍历全部会话。
     * 本地未命中（目标在其他节点）时才走 Redis 转发。
     */
    void sendToUser(String targetUsername, Object message) throws IOException {
        String jsonMessage = objectMapper.writeValueAsString(message);
        WebSocketSession targetSession = targetUsername == null ? null : userSessions.get(targetUsername);
        if (targetSession != null && targetSession.isOpen()) {
            // 走扇出引擎的有界队列，避免直接阻塞当前处理线程
            fanoutEngine.sendTo(targetSession, new TextMessage(jsonMessage));
            return;
        }
        redisMessagePublisher.publishToUser("temporary_chat", targetUsername, jsonMessage);
    }

    @Override
    public String channel() {
        return "/wss/lts-chat";
    }
}