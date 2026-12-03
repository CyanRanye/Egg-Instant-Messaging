package com.im.pivot.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.model.*;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.client.SfuInternalClient;
import com.im.pivot.service.NicknameService;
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
 *   <li>{@code lts:room:{name}} Hash — 房间元数据（name/owner/passwordHash），key 存在即房间存在，带 TTL 兜底</li>
 *   <li>{@code lts:memberinfo:{name}} Hash — 成员信息：field=账户号，value=昵称|头像|IP，HLEN 即在线人数</li>
 * </ul>
 * 实名化后身份一律取自 JWT 握手属性，成员信息中的账户号不接受客户端自带。
 * 成员集合从 Set 改为 Hash，是为了在不额外查库的前提下随房间广播下发头像/昵称/IP。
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
    private final NicknameService nicknameService;
    private final SfuInternalClient sfuInternalClient;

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
    /** 房间成员信息 Hash Key 前缀，与 ROOM_PREFIX 区分以确保扫描房间时不会混入成员集合 */
    private static final String MEMBERS_PREFIX = "lts:memberinfo:";
    /** 房间 ID 反查索引 Key 前缀 */
    private static final String ROOM_ID_PREFIX = "lts:roomid:";
    /** 房间 ID 长度 */
    private static final int ROOM_ID_LENGTH = 15;

    /** 单房间人数上限 */
    private static final int MAX_ROOM_USERS = 26;

    /**
     * 房间存活 TTL（秒）。由定时任务按本节点活跃房间续期，最后一人离开时立即删除；
     * 节点崩溃导致成员残留时由 TTL 兜底清理，避免幽灵房间长期占位。
     * 取 30 分钟而非更长：残留成员会让重连用户收到「用户名已存在」，需要尽快自愈。
     */
    private static final long ROOM_TTL_SECONDS = 1800L;

    /** 房间 ID 索引 TTL：比房间稍长，避免房间续期后索引先过期导致快速入房失效 */
    private static final long ROOM_ID_TTL_SECONDS = 3600L;

    /** 房间 TTL 续期间隔（秒），需明显小于 ROOM_TTL_SECONDS */
    private static final long ROOM_RENEW_INTERVAL_SECONDS = 60L;

    private static final ScheduledExecutorService ROOM_TTL_RENEWER =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "lts-room-ttl-renewer");
                t.setDaemon(true);
                return t;
            });

    /**
     * 建房：返回 1 成功 / 0 房间已存在。
     * ARGV: 1=房间名 2=创建时间 3=房主 4=密码哈希 5=房间ID 6=房间TTL 7=房间ID索引TTL
     * KEYS: 1=房间元数据 2=房间ID反查索引（roomId → roomName）
     */
    private static final DefaultRedisScript<Long> CREATE_ROOM = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 1 then return 0 end
            redis.call('HSET', KEYS[1], 'name', ARGV[1], 'createdAt', ARGV[2],
                       'owner', ARGV[3], 'passwordHash', ARGV[4], 'roomId', ARGV[5])
            redis.call('EXPIRE', KEYS[1], ARGV[6])
            redis.call('SET', KEYS[2], ARGV[1], 'EX', ARGV[7])
            return 1
            """, Long.class);

    /**
     * 入房：返回 1 成功 / -1 房间不存在 / -2 账户号已占用 / -3 房间已满 / -4 密码错误。
     * ARGV: 1=username 2=memberInfo 3=passwordHash(用户输入) 4=maxUsers 5=ttl
     */
    private static final DefaultRedisScript<Long> JOIN_ROOM = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 0 then return -1 end
            if redis.call('HEXISTS', KEYS[2], ARGV[1]) == 1 then return -2 end
            if redis.call('HLEN', KEYS[2]) >= tonumber(ARGV[4]) then return -3 end
            local expected = redis.call('HGET', KEYS[1], 'passwordHash')
            if expected and expected ~= '' and expected ~= ARGV[3] then return -4 end
            redis.call('HSET', KEYS[2], ARGV[1], ARGV[2])
            redis.call('EXPIRE', KEYS[1], ARGV[5])
            redis.call('EXPIRE', KEYS[2], ARGV[5])
            return 1
            """, Long.class);

    /** 退房：移除成员；房主离开时把房主转给在场第一个成员；房间空则连同元数据一起删除 */
    private static final DefaultRedisScript<Long> LEAVE_ROOM = new DefaultRedisScript<>("""
            redis.call('HDEL', KEYS[2], ARGV[1])
            local remaining = redis.call('HLEN', KEYS[2])
            if remaining == 0 then
              local rid = redis.call('HGET', KEYS[1], 'roomId')
              redis.call('DEL', KEYS[1])
              redis.call('DEL', KEYS[2])
              if rid then redis.call('DEL', ARGV[2] .. rid) end
              return 0
            end
            if redis.call('HGET', KEYS[1], 'owner') == ARGV[1] then
              local members = redis.call('HKEYS', KEYS[2])
              redis.call('HSET', KEYS[1], 'owner', members[1])
            end
            return remaining
            """, Long.class);

    /** 房主踢人：ARGV 1=操作者 2=目标；返回 1 成功 / -1 非房主 / -2 目标不在房 */
    private static final DefaultRedisScript<Long> KICK_USER = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'owner') ~= ARGV[1] then return -1 end
            if redis.call('HEXISTS', KEYS[2], ARGV[2]) == 0 then return -2 end
            redis.call('HDEL', KEYS[2], ARGV[2])
            return 1
            """, Long.class);

    /** 转让房主：ARGV 1=操作者 2=新房主；返回 1 成功 / -1 非房主 / -2 目标不在房 */
    private static final DefaultRedisScript<Long> TRANSFER_OWNER = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'owner') ~= ARGV[1] then return -1 end
            if redis.call('HEXISTS', KEYS[2], ARGV[2]) == 0 then return -2 end
            redis.call('HSET', KEYS[1], 'owner', ARGV[2])
            return 1
            """, Long.class);

    /** 房主改密：ARGV 1=操作者 2=新密码哈希（空串=取消密码）；返回 1 成功 / -1 非房主 */
    private static final DefaultRedisScript<Long> CHANGE_PASSWORD = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'owner') ~= ARGV[1] then return -1 end
            redis.call('HSET', KEYS[1], 'passwordHash', ARGV[2])
            return 1
            """, Long.class);

    /** 解散房间：ARGV 1=操作者；返回 1 成功 / -1 非房主 */
    private static final DefaultRedisScript<Long> DISSOLVE_ROOM = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'owner') ~= ARGV[1] then return -1 end
            local rid = redis.call('HGET', KEYS[1], 'roomId')
            redis.call('DEL', KEYS[1])
            redis.call('DEL', KEYS[2])
            if rid then redis.call('DEL', ARGV[2] .. rid) end
            return 1
            """, Long.class);

    private static String roomKey(String roomName) {
        return ROOM_PREFIX + roomName;
    }

    private static String membersKey(String roomName) {
        return MEMBERS_PREFIX + roomName;
    }

    /** 房间 ID 反查索引 Key：lts:roomid:{roomId} -> 房间名 */
    private static String roomIdKey(String roomId) {
        return ROOM_ID_PREFIX + roomId;
    }

    /** 房间 ID 字符集：大小写字母 + 数字（去掉易混淆的 0/O、1/l/I） */
    private static final char[] ROOM_ID_ALPHABET =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789".toCharArray();
    private static final java.security.SecureRandom ROOM_ID_RANDOM = new java.security.SecureRandom();

    /** 生成 15 位房间 ID */
    private static String generateRoomId() {
        StringBuilder sb = new StringBuilder(ROOM_ID_LENGTH);
        for (int i = 0; i < ROOM_ID_LENGTH; i++) {
            sb.append(ROOM_ID_ALPHABET[ROOM_ID_RANDOM.nextInt(ROOM_ID_ALPHABET.length)]);
        }
        return sb.toString();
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
            // 元数据过期说明原房主/密码信息也已丢失：按在场第一个成员继任房主，密码清空（公开房）
            String successor = "";
            for (Map.Entry<String, String> entry : sessionToRoomMap.entrySet()) {
                if (roomName.equals(entry.getValue())) {
                    String candidate = sessionToUsernameMap.get(entry.getKey());
                    if (candidate != null && !candidate.isBlank()) {
                        successor = candidate;
                        break;
                    }
                }
            }
            // 重建时房间 ID 也重新生成：旧的索引键已随元数据一起过期
            String newRoomId = generateRoomId();
            stringRedisTemplate.execute(
                    CREATE_ROOM,
                    List.of(roomKey(roomName), roomIdKey(newRoomId)),
                    roomName,
                    String.valueOf(System.currentTimeMillis()),
                    successor,
                    "",
                    newRoomId,
                    String.valueOf(ROOM_TTL_SECONDS),
                    String.valueOf(ROOM_ID_TTL_SECONDS));
            for (Map.Entry<String, String> entry : sessionToRoomMap.entrySet()) {
                if (!roomName.equals(entry.getValue())) continue;
                String username = sessionToUsernameMap.get(entry.getKey());
                WebSocketSession memberSession = sessions.get(entry.getKey());
                if (username != null && memberSession != null) {
                    stringRedisTemplate.opsForHash().put(
                            membersKey(roomName), username,
                            serializeMemberInfo(memberSession, username, roomName));
                }
            }
            stringRedisTemplate.expire(membersKey(roomName), ROOM_TTL_SECONDS, TimeUnit.SECONDS);
            log.info("临时聊天室 {} 元数据已过期，按本节点在线成员重建（继任房主 {}）", roomName, successor);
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
                case "QUICK_JOIN":
                    handleQuickJoin(session, objectMapper.treeToValue(rootNode, QuickJoinMessage.class));
                    break;
                case "OWNER_ACTION":
                    handleOwnerAction(session, objectMapper.treeToValue(rootNode, OwnerActionMessage.class));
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
                    // SFU 媒体信令：sfu_xxx 由本服务透传给 sfu-server（native 语音房）。
                    // 管理类指令在白名单处拦截，与直播通道保持同一套安全边界。
                    if (type != null && type.startsWith("sfu_")) {
                        handleSfuSignal(session, type, rootNode);
                    } else {
                        throw new IllegalArgumentException();
                    }
                    break;
            }
        } catch (Exception e) {
            sendError(session, e.getMessage());
        }
    }

    /** 从 JWT 握手属性取实名账户号，取不到直接拒绝（fail-closed） */
    private String authenticatedUsername(WebSocketSession session) {
        Object raw = session.getAttributes().get("username");
        if (raw == null || raw.toString().isBlank()) {
            throw new IllegalArgumentException("身份未认证，请重新登录");
        }
        return raw.toString();
    }

    /** 密码哈希：不落明文，仅用于相等比较。房间名参与盐值，避免不同房间同密码撞哈希 */
    private static String passwordHash(String roomName, String password) {
        if (password == null || password.isEmpty()) return "";
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest((roomName + "\u0000" + password).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private void handleCreateRoom(WebSocketSession session, CreateRoomMessage message) throws IOException {
        String username = authenticatedUsername(session);
        String roomName = message.getRoomName();
        if (roomName == null || roomName.trim().isEmpty()) {
            throw new IllegalArgumentException("房间名不能为空");
        }
        String hash = passwordHash(roomName, message.getPassword());
        String roomId = generateRoomId();

        // 原子占位：多个节点同时创建同名房间时只有一个成功；创建者即房主
        Long created = stringRedisTemplate.execute(
                CREATE_ROOM,
                List.of(roomKey(roomName), roomIdKey(roomId)),
                roomName,
                String.valueOf(System.currentTimeMillis()),
                username,
                hash,
                roomId,
                String.valueOf(ROOM_TTL_SECONDS),
                String.valueOf(ROOM_ID_TTL_SECONDS));
        if (created == null || created == 0L) {
            throw new IllegalArgumentException("房间已存在");
        }

        joinRoom(session, roomName, username, hash);
    }

    private void handleJoinRoom(WebSocketSession session, JoinRoomMessage message) throws IOException {
        String username = authenticatedUsername(session);
        String roomName = message.getRoomName();
        if (roomName == null || roomName.trim().isEmpty()) {
            throw new IllegalArgumentException("房间名不能为空");
        }
        joinRoom(session, roomName, username, passwordHash(roomName, message.getPassword()));
    }

    /** 快速入房：按 15 位房间 ID 反查房间名，再走与普通入房完全相同的校验流程 */
    private void handleQuickJoin(WebSocketSession session, QuickJoinMessage message) throws IOException {
        String username = authenticatedUsername(session);
        String roomId = message.getRoomId();
        if (roomId == null || roomId.isBlank()) {
            throw new IllegalArgumentException("请输入房间 ID");
        }
        String roomName = stringRedisTemplate.opsForValue().get(roomIdKey(roomId.trim()));
        if (roomName == null || roomName.isBlank()) {
            throw new IllegalArgumentException("房间不存在或已结束");
        }
        // 房间元数据可能已过期但索引还在（TTL 差异），这里以房间 hash 是否存在为准
        if (!Boolean.TRUE.equals(stringRedisTemplate.hasKey(roomKey(roomName)))) {
            stringRedisTemplate.delete(roomIdKey(roomId.trim()));
            throw new IllegalArgumentException("房间不存在或已结束");
        }
        joinRoom(session, roomName, username, passwordHash(roomName, message.getPassword()));
    }

    /**
     * 入房：先在 Redis 内完成「存在性 / 重名 / 满员 / 密码」四项校验并写入成员信息，
     * 成功后才改动本地会话映射，避免校验失败时用户已经丢了原房间。
     */
    private void joinRoom(WebSocketSession session, String roomName, String username,
                          String passwordHash) throws IOException {
        String memberInfo = serializeMemberInfo(session, username, roomName);
        Long result = stringRedisTemplate.execute(
                JOIN_ROOM,
                List.of(roomKey(roomName), membersKey(roomName)),
                username,
                memberInfo,
                passwordHash,
                String.valueOf(MAX_ROOM_USERS),
                String.valueOf(ROOM_TTL_SECONDS));
        int code = result == null ? -1 : result.intValue();
        switch (code) {
            case -1 -> throw new IllegalArgumentException("房间不存在");
            case -2 -> throw new IllegalArgumentException("该账号已在房间中");
            case -3 -> throw new IllegalArgumentException("房间已满(最多" + MAX_ROOM_USERS + "人)");
            case -4 -> throw new IllegalArgumentException("房间密码错误");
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

        List<MemberInfo> users = roomMembers(roomName);
        String owner = roomOwner(roomName);

        // 通知用户加入成功
        JoinSuccessMessage successMessage = new JoinSuccessMessage();
        successMessage.setRoomName(roomName);
        successMessage.setRoomId(roomIdOf(roomName));
        successMessage.setUsername(username);
        successMessage.setUsers(users);
        successMessage.setOwner(owner);
        successMessage.setLocked(roomLocked(roomName));
        sendJson(session, successMessage);

        // 广播新用户加入
        UserJoinMessage joinMessage = new UserJoinMessage();
        joinMessage.setUsername(username);
        joinMessage.setUsers(users);
        joinMessage.setOwner(owner);
        broadcast(roomName, joinMessage);
    }

    /** 把实名信息序列化为 memberinfo Hash 的 value：nickname|avatar|ipRegion|owner */
    private String serializeMemberInfo(WebSocketSession session, String username, String roomName) {
        Object nicknameRaw = session.getAttributes().get("nickname");
        String nickname = nicknameRaw == null || nicknameRaw.toString().isBlank()
                ? username : nicknameRaw.toString();
        Object avatarRaw = session.getAttributes().get("avatar");
        String avatar = avatarRaw == null ? "" : avatarRaw.toString();
        // 只存 IP 属地，不存原始 IP：成员列表对外展示受 IP 属地合规约束
        Object regionRaw = session.getAttributes().get("ipRegion");
        String ipRegion = regionRaw == null ? "" : regionRaw.toString();
        boolean owner = username.equals(roomOwner(roomName));
        return String.join("\u0001", nickname, avatar, ipRegion, String.valueOf(owner));
    }

    /** 房主账户号（缺失时回落为空，由 JOIN_SUCCESS 的 owner 字段体现） */
    private String roomOwner(String roomName) {
        Object raw = stringRedisTemplate.opsForHash().get(roomKey(roomName), "owner");
        return raw == null ? "" : raw.toString();
    }

    /** 房间对外 ID */
    private String roomIdOf(String roomName) {
        Object raw = stringRedisTemplate.opsForHash().get(roomKey(roomName), "roomId");
        return raw == null ? "" : raw.toString();
    }

    /** 房主昵称：从成员信息里取，取不到回落账户号 */
    private String roomOwnerNickname(String roomName, List<MemberInfo> members) {
        String owner = roomOwner(roomName);
        if (owner.isBlank()) return "";
        for (MemberInfo m : members) {
            if (owner.equals(m.getUsername())) {
                return m.getNickname() == null || m.getNickname().isBlank() ? owner : m.getNickname();
            }
        }
        return nicknameService.of(owner);
    }

    /** 房间是否设密码 */
    private boolean roomLocked(String roomName) {
        Object raw = stringRedisTemplate.opsForHash().get(roomKey(roomName), "passwordHash");
        return raw != null && !raw.toString().isEmpty();
    }

    /**
     * 房主操作：踢人 / 改密 / 解散。操作者身份固定取 JWT 账户号，权限在 Redis Lua 内校验。
     * 客户端传来的 targetUsername / password 只是参数，不能冒充房主。
     */
    private void handleOwnerAction(WebSocketSession session, OwnerActionMessage message) throws IOException {
        String operator = authenticatedUsername(session);
        String roomName = sessionToRoomMap.get(session.getId());
        if (roomName == null) {
            throw new IllegalArgumentException("你不在任何房间中");
        }
        String action = message.getAction();
        if (action == null) {
            throw new IllegalArgumentException("操作类型不能为空");
        }

        switch (action) {
            case "kick" -> {
                String target = message.getTargetUsername();
                if (target == null || target.isBlank() || target.equals(operator)) {
                    throw new IllegalArgumentException("不能踢自己");
                }
                Long result = stringRedisTemplate.execute(
                        KICK_USER, List.of(roomKey(roomName), membersKey(roomName)), operator, target);
                if (result == null || result == -1L) throw new IllegalArgumentException("只有房主能踢人");
                if (result == -2L) throw new IllegalArgumentException("该用户不在房间中");

                // 通知被踢者并清理其 session 映射；被踢者可能在其他节点，走 Redis 点对点投递
                Map<String, Object> kicked = new LinkedHashMap<>();
                kicked.put("type", "KICKED_FROM_ROOM");
                kicked.put("roomName", roomName);
                kicked.put("reason", "被房主移出房间");
                sendToUser(target, kicked);
                evictLocalMember(target, roomName);

                broadcastMembers(roomName, "房主移出了 " + target);
            }
            case "change_password" -> {
                String hash = passwordHash(roomName, message.getPassword());
                Long result = stringRedisTemplate.execute(
                        CHANGE_PASSWORD, List.of(roomKey(roomName)), operator, hash);
                if (result == null || result == -1L) throw new IllegalArgumentException("只有房主能修改密码");
                sendJson(session, jsonOf("ROOM_PASSWORD_CHANGED",
                        "locked", roomLocked(roomName)));
            }
            case "dissolve" -> {
                // ARGV[2] 是房间 ID 索引前缀，脚本用它删掉 lts:roomid:{id} 反查键，
                // 漏传会让 Lua 拼接 nil 直接抛 "Error in execution"
                Long result = stringRedisTemplate.execute(
                        DISSOLVE_ROOM,
                        List.of(roomKey(roomName), membersKey(roomName)),
                        operator,
                        ROOM_ID_PREFIX);
                if (result == null || result == -1L) throw new IllegalArgumentException("只有房主能解散房间");

                Map<String, Object> dissolved = new LinkedHashMap<>();
                dissolved.put("type", "ROOM_DISSOLVED");
                dissolved.put("roomName", roomName);
                dissolved.put("reason", "房主已解散房间");
                broadcast(roomName, dissolved);

                // 清掉本节点所有成员在该房间的映射与频道注册
                for (Map.Entry<String, String> entry : new HashMap<>(sessionToRoomMap).entrySet()) {
                    if (!roomName.equals(entry.getValue())) continue;
                    String sid = entry.getKey();
                    String user = sessionToUsernameMap.get(sid);
                    if (user != null) userSessions.remove(user, sid.equals(session.getId()) ? session : userSessions.get(user));
                    fanoutEngine.unregister(sid, roomChannel(roomName));
                    sessionToRoomMap.remove(sid);
                    sessionToUsernameMap.remove(sid);
                }
                notifyAllClientsAboutRoomList();
            }
            case "transfer" -> {
                String target = message.getTargetUsername();
                if (target == null || target.isBlank() || target.equals(operator)) {
                    throw new IllegalArgumentException("不能转让给自己");
                }
                Long result = stringRedisTemplate.execute(
                        TRANSFER_OWNER, List.of(roomKey(roomName), membersKey(roomName)), operator, target);
                if (result == null || result == -1L) throw new IllegalArgumentException("只有房主能转让房间");
                if (result == -2L) throw new IllegalArgumentException("该用户不在房间中");

                // 成员信息里的 owner 标记要同步刷新，否则两端都显示不出皇冠
                refreshOwnerFlags(roomName, target);
                broadcastMembers(roomName, target + " 已成为新房主");
            }
            default -> throw new IllegalArgumentException("未知房主操作: " + action);
        }
    }

    /** 转让后重写成员信息里的 owner 标记：新房主 true，其余 false */
    private void refreshOwnerFlags(String roomName, String newOwner) {
        List<MemberInfo> members = roomMembers(roomName);
        for (MemberInfo m : members) {
            String raw = stringRedisTemplate.<String, String>opsForHash().get(membersKey(roomName), m.getUsername());
            if (raw == null) continue;
            String[] parts = raw.split("\u0001", -1);
            if (parts.length < 4) continue;
            String rebuilt = String.join("\u0001", parts[0], parts[1], parts[2],
                    String.valueOf(m.getUsername().equals(newOwner)));
            stringRedisTemplate.opsForHash().put(membersKey(roomName), m.getUsername(), rebuilt);
        }
    }

    /** 被踢用户在本地节点时，清掉其房间/频道/会话映射 */
    private void evictLocalMember(String username, String roomName) {
        WebSocketSession targetSession = userSessions.get(username);
        if (targetSession == null) return;
        String sid = targetSession.getId();
        fanoutEngine.unregister(sid, roomChannel(roomName));
        sessionToRoomMap.remove(sid);
        sessionToUsernameMap.remove(sid);
        sessions.remove(sid);
        userSessions.remove(username, targetSession);
    }

    private Map<String, Object> jsonOf(String type, Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("type", type);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put(kv[i].toString(), kv[i + 1]);
        }
        return map;
    }

    /** 广播最新成员列表（房主操作后调用，保证各端成员信息一致） */
    private void broadcastMembers(String roomName, String systemNotice) throws IOException {
        Map<String, Object> update = new LinkedHashMap<>();
        update.put("type", "MEMBERS_UPDATE");
        update.put("users", roomMembers(roomName));
        update.put("owner", roomOwner(roomName));
        update.put("locked", roomLocked(roomName));
        if (systemNotice != null && !systemNotice.isBlank()) {
            update.put("notice", systemNotice);
        }
        broadcast(roomName, update);
    }

    /** 从握手属性取字符串，缺失返回空串 */
    private static String attrOf(WebSocketSession session, String key) {
        Object raw = session.getAttributes().get(key);
        return raw == null ? "" : raw.toString();
    }

    /** 展示昵称：优先握手属性里的昵称，缺失回落账户号 */
    private static String nicknameOf(WebSocketSession session, String username) {
        String nickname = attrOf(session, "nickname");
        return nickname.isBlank() ? username : nickname;
    }

    private void handleSendMessage(WebSocketSession session, ChatMessage message) throws IOException {
        String sessionId = session.getId();
        String roomName = sessionToRoomMap.get(sessionId);

        if (roomName == null) {
            throw new IllegalArgumentException("你不在任何房间中");
        }

        String username = sessionToUsernameMap.get(sessionId);
        message.setUsername(username);
        // 实名信息由服务端填充，客户端传什么都不采信
        message.setNickname(nicknameOf(session, username));
        message.setAvatar(attrOf(session, "avatar"));
        message.setIpRegion(attrOf(session, "ipRegion"));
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
            // ARGV[2] 同样是房间 ID 索引前缀（房间清空时一并删反查键）
            stringRedisTemplate.execute(
                    LEAVE_ROOM,
                    List.of(roomKey(roomName), membersKey(roomName)),
                    username,
                    ROOM_ID_PREFIX);

            // 广播用户离开（消息体携带跨节点的完整成员列表与新房主）
            UserLeaveMessage leaveMessage = new UserLeaveMessage();
            leaveMessage.setUsername(username);
            leaveMessage.setUsers(roomMembers(roomName));
            leaveMessage.setOwner(roomOwner(roomName));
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

        // 每个房间四条：HLEN（人数）+ HGET passwordHash（是否上锁）+ HGET roomId + HGET owner
        List<Object> results = null;
        try {
            results = stringRedisTemplate.executePipelined(
                    (RedisCallback<Object>) connection -> {
                        for (String roomName : roomNames) {
                            byte[] memberKey = membersKey(roomName).getBytes(StandardCharsets.UTF_8);
                            byte[] roomKeyBytes = roomKey(roomName).getBytes(StandardCharsets.UTF_8);
                            connection.hashCommands().hLen(memberKey);
                            connection.hashCommands().hGet(roomKeyBytes, "passwordHash".getBytes(StandardCharsets.UTF_8));
                            connection.hashCommands().hGet(roomKeyBytes, "roomId".getBytes(StandardCharsets.UTF_8));
                            connection.hashCommands().hGet(roomKeyBytes, "owner".getBytes(StandardCharsets.UTF_8));
                        }
                        return null;
                    });
        } catch (Exception e) {
            // 降级：pipeline 失败时列表仍可用，人数按 0、是否上锁按 false
            log.warn("批量读取临时聊天室元数据失败: count={}, error={}", roomNames.size(), e.getMessage());
        }

        for (int i = 0; i < roomNames.size(); i++) {
            String roomName = roomNames.get(i);
            int userCount = 0;
            boolean locked = false;
            String roomId = "";
            String owner = "";
            if (results != null) {
                Object countRaw = at(results, i * 4);
                if (countRaw instanceof Number number) userCount = number.intValue();
                Object lockRaw = at(results, i * 4 + 1);
                locked = lockRaw != null && !lockRaw.toString().isEmpty();
                Object idRaw = at(results, i * 4 + 2);
                roomId = idRaw == null ? "" : idRaw.toString();
                Object ownerRaw = at(results, i * 4 + 3);
                owner = ownerRaw == null ? "" : ownerRaw.toString();
            }
            // 房主昵称直接从成员 hash 取，避免每个房间再查一次库
            String ownerNickname = owner.isBlank() ? "" : nicknameOfMember(roomName, owner);
            roomInfos.add(new RoomInfo(roomName, roomId, userCount, ownerNickname, locked));
        }
        return roomInfos;
    }

    /**
     * 用 SCAN 游标收集房间名：只返回去掉 {@link #ROOM_PREFIX} 后的房间名，
     * 与 {@code lts:memberinfo:{roomName}} 的键结构保持一致。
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

    /** 读取房间完整实名成员列表（跨节点）。value 为 nickname|avatar|ip|owner 四段 */
    private List<MemberInfo> roomMembers(String roomName) {
        Map<Object, Object> entries = stringRedisTemplate.opsForHash().entries(membersKey(roomName));
        List<MemberInfo> result = new ArrayList<>();
        if (entries == null) return result;
        for (Map.Entry<Object, Object> entry : entries.entrySet()) {
            String username = entry.getKey() == null ? "" : entry.getKey().toString();
            String raw = entry.getValue() == null ? "" : entry.getValue().toString();
            String[] parts = raw.split("\u0001", -1);
            String nickname = parts.length > 0 ? parts[0] : username;
            String avatar = parts.length > 1 ? parts[1] : "";
            String ipRegion = parts.length > 2 ? parts[2] : "";
            boolean owner = parts.length > 3 && Boolean.parseBoolean(parts[3]);
            result.add(new MemberInfo(username, nickname, avatar, ipRegion, owner));
        }
        result.sort(Comparator.comparing(MemberInfo::getUsername));
        return result;
    }

    /** 安全取 pipeline 结果，越界返回 null */
    private static Object at(List<Object> list, int index) {
        return index < list.size() ? list.get(index) : null;
    }

    /** 从成员 hash 中取指定账号的昵称，缺失回落账户号 */
    private String nicknameOfMember(String roomName, String username) {
        Object raw = stringRedisTemplate.opsForHash().get(membersKey(roomName), username);
        if (raw == null) return username;
        String[] parts = raw.toString().split("\u0001", -1);
        String nickname = parts.length > 0 ? parts[0] : "";
        return nickname.isBlank() ? username : nickname;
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
    // ==================== SFU 媒体信令透传（native 语音房）====================
    // 复用直播通道的 sfu-server：浏览器 -> Spring -> sfu-server -> Spring -> 浏览器
    // 房间号用语音房名，与直播房间号段天然隔离（sfu-server 按 roomId 建独立 Router）

    /** 语音房在 sfu-server 上的房间号前缀，与直播房间号段隔离 */
    private static final String SFU_ROOM_PREFIX = "voice:";

    /** 与直播一致的 SFU 用户信令白名单，管理类指令（close_room 等）绝不开放 */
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

    private void handleSfuSignal(WebSocketSession session, String type, JsonNode msg) throws IOException {
        String roomName = sessionToRoomMap.get(session.getId());
        if (roomName == null) {
            sendSfuResponse(session, msg.path("requestId").asText(), false, null, "你不在任何房间中");
            return;
        }
        String username = authenticatedUsername(session);
        String sfuType = type.substring("sfu_".length());
        if (!ALLOWED_SFU_TYPES.contains(sfuType)) {
            sendSfuResponse(session, msg.path("requestId").asText(), false, null,
                    "不允许的 SFU 信令类型: " + sfuType);
            return;
        }
        JsonNode payloadNode = msg.get("payload");
        Object payload = payloadNode == null || payloadNode.isNull()
                ? Collections.emptyMap()
                : objectMapper.convertValue(payloadNode, Map.class);

        // 加命名空间前缀：语音房名是用户自定义的，可能与直播房间号（room_xxx）撞名。
        // sfu-server 按 roomId 建独立 Router，一旦撞名会共用同一房间，串流且互相影响销毁。
        sfuInternalClient.request(SFU_ROOM_PREFIX + roomName, username, session.getId(), sfuType, payload)
                .whenComplete((data, ex) -> {
                    String requestId = msg.path("requestId").asText();
                    if (ex == null) {
                        sendSfuResponse(session, requestId, true, data, null);
                    } else {
                        sendSfuResponse(session, requestId, false, null, ex.getMessage());
                    }
                });
    }

    private void sendSfuResponse(WebSocketSession session, String requestId, boolean ok,
                                 Object data, String error) {
        if (session == null || !session.isOpen()) return;
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("type", "sfu_response");
        response.put("requestId", requestId);
        response.put("ok", ok);
        if (ok) response.put("data", data);
        else response.put("error", error);
        sendJson(session, response);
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