package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.RocketMQConfig;
import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.model.WsErrorCode;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.entity.ChatGroupMessage;
import com.im.pivot.entity.Group;
import com.im.pivot.entity.User;
import com.im.pivot.mq.MqBusyException;
import com.im.pivot.mq.MqChannel;
import com.im.pivot.mq.MqSendGate;
import com.im.pivot.repository.GroupMemberRepository;
import com.im.pivot.repository.GroupRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.GroupBotService;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.SensitiveWordService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendCallback;
import org.apache.rocketmq.client.producer.SendResult;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 负责群聊的聊天、消息转发、断开连接等
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GroupChatWebSocketHandler extends TextWebSocketHandler implements WsChannelMonitor {
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final GroupRepository groupRepository;
    private final MqSendGate mqSendGate;
    private final IpRegionService ipRegionService;
    private final SensitiveWordService sensitiveWordService;
    private final WorldFanoutEngine fanoutEngine;
    private final NicknameService nicknameService;
    private final UserRepository userRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final GroupBotService groupBotService;

    /** 反压拒绝后建议客户端等待的毫秒数 */
    private static final int BUSY_RETRY_AFTER_MS = 500;
    /** 语音消息时长上限（与私聊/微信一致） */
    private static final int VOICE_MAX_SECONDS = 60;
    /** 语音在对象存储中的 key 前缀（对外 /uploads/chat-mp3/…） */
    private static final String VOICE_PATH_PREFIX = "chat-mp3/";
    /** 视频在对象存储中的 key 前缀（对外 /uploads/chat-mp4/…） */
    private static final String VIDEO_PATH_PREFIX = "chat-mp4/";

    // 存储用户当前所在的群聊: key是sessionId，value是群ID
    private final Map<String, Long> userCurrentGroup = new ConcurrentHashMap<>();
    // 存储用户名: key是sessionId，value是用户名
    private final Map<String, String> sessionUserMap = new ConcurrentHashMap<>();

    private static String groupChannel(Long groupId) {
        return "group:" + groupId;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        SessionRegistry.get().register(channel(), session);
        String username = (String) session.getAttributes().get("username");
        /**
         * 发送者身份只在建连时解析一次：userId 由握手用户名查库得到并写入会话，
         * 后续消息一律以会话为准，客户端无法伪造发送者；查不到按未认证处理
         */
        Long userId = username == null ? null
                : userRepository.findByUsername(username).map(User::getId).orElse(null);
        if (username != null && userId != null) {
            sessionUserMap.put(session.getId(), username);
            session.getAttributes().put("userId", userId);
        } else {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason("未认证"));
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String sessionId = session.getId();
        String username = sessionUserMap.get(sessionId);
        if (username == null) {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason("User not identified"));
            return;
        }

        try {
            Map<String, Object> payload = objectMapper.readValue(message.getPayload(), Map.class);
            String type = (String) payload.get("type");

            switch (type) {
                case "join":
                    Long joinGroupId = toLong(payload.get("groupId"));
                    if (joinGroupId == null) {
                        sendJson(session, Map.of(
                                "type", "error",
                                "message", "Missing groupId"
                        ));
                        return;
                    }
                    handleJoinGroup(session, username, joinGroupId);
                    break;
                case "message":
                    handleGroupMessage(session, username, payload);
                    break;
                case "summon_bot":
                    handleSummonBot(session, username, payload);
                    break;
                case "leave":
                    handleLeaveGroup(session);
                    break;
            }
        } catch (Exception e) {
            sendJson(session, Map.of(
                    "type", "error",
                    "message", "Invalid message format"
            ));
        }
    }

    private void handleJoinGroup(WebSocketSession session, String username, Long groupId) throws IOException {
        // 验证用户是否是该群成员
        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent() || !groupMemberRepository.existsByGroupIdAndUsername(groupId, username)) {
            sendJson(session, Map.of(
                    "type", "error",
                    "message", "You are not a member of this group or group does not exist"
            ));
            return;
        }

        // 离开之前的群聊
        handleLeaveGroup(session);

        // 加入新群聊：注册到 group:{id} 频道，由扇出引擎异步发送
        userCurrentGroup.put(session.getId(), groupId);
        fanoutEngine.register(session, groupChannel(groupId));

        // 发送加入成功消息
        sendJson(session, Map.of(
                "type", "joined",
                "groupId", groupId
        ));
    }

    private void handleGroupMessage(WebSocketSession session, String username, Map<String, Object> payload) throws IOException {
        Long currentGroupId = userCurrentGroup.get(session.getId());
        if (currentGroupId == null) {
            sendJson(session, Map.of(
                    "type", "error",
                    "message", "You are not in any group"
            ));
            return;
        }

        String content = (String) payload.get("content");
        // 敏感词过滤（打码后再走持久化/扩散链路）
        if (content != null) {
            content = sensitiveWordService.filter(content);
        }
        String imagePath = (String) payload.get("imagePath");
        Object clientId = payload.get("clientId");

        /**
         * 发送者 ID 只取会话属性（建连时按握手用户名查库写入），
         * 客户端上报的 senderId 仅做兼容校验，与会话不一致直接拒绝，
         * 避免伪造任意发送者进入 MQ、落库与扩散
         */
        Long sessionUserId = toLong(session.getAttributes().get("userId"));
        Long clientSenderId = toLong(payload.get("senderId"));
        if (sessionUserId == null) {
            sendError(session, clientId, WsErrorCode.BAD_REQUEST, "会话未认证", null);
            return;
        }
        if (clientSenderId != null && !clientSenderId.equals(sessionUserId)) {
            log.warn("群聊消息 senderId 与会话不一致: session={}, clientSenderId={}, sessionUserId={}",
                    session.getId(), clientSenderId, sessionUserId);
            sendError(session, clientId, WsErrorCode.BAD_REQUEST, "senderId 与会话身份不一致", null);
            return;
        }
        Long senderId = sessionUserId;

        Integer msgType = toInt(payload.get("msgType"));
        Integer voiceDuration = toInt(payload.get("voiceDuration"));
        // 兼容未带 msgType 的老客户端：有媒体路径就是图片，否则纯文本
        if (msgType == null) {
            msgType = (imagePath != null && !imagePath.isBlank())
                    ? ChatGroupMessage.TYPE_IMAGE : ChatGroupMessage.TYPE_TEXT;
        }
        if (msgType == ChatGroupMessage.TYPE_VOICE) {
            // 语音只允许走统一上传通道落下的 chat-mp3/ 前缀，
            // 否则客户端可以塞任意 key，让全群成员去 /uploads/** 拉别的东西
            String voicePath = imagePath == null ? "" : imagePath.trim();
            if (!voicePath.startsWith(VOICE_PATH_PREFIX) || !voicePath.toLowerCase().endsWith(".mp3")) {
                sendError(session, clientId, WsErrorCode.BAD_REQUEST, "语音文件路径不合法", null);
                return;
            }
            imagePath = voicePath;
            // 语音消息不带文本；时长服务端兜底钳制
            content = "";
            voiceDuration = voiceDuration == null ? 0 : voiceDuration;
            voiceDuration = Math.max(1, Math.min(VOICE_MAX_SECONDS, voiceDuration));
        } else if (msgType == ChatGroupMessage.TYPE_VIDEO) {
            // 视频同样只允许 chat-mp4/ + .mp4，避免客户端塞任意 key 让全群去拉
            String videoPath = imagePath == null ? "" : imagePath.trim();
            if (!videoPath.startsWith(VIDEO_PATH_PREFIX) || !videoPath.toLowerCase().endsWith(".mp4")) {
                sendError(session, clientId, WsErrorCode.BAD_REQUEST, "视频文件路径不合法", null);
                return;
            }
            imagePath = videoPath;
            // 视频消息不带文本，也没有时长
            content = "";
            voiceDuration = null;
        } else if (msgType == ChatGroupMessage.TYPE_IMAGE) {
            if (imagePath == null || imagePath.isBlank()) {
                sendError(session, clientId, WsErrorCode.BAD_REQUEST, "图片路径不能为空", null);
                return;
            }
            voiceDuration = null;
        } else {
            msgType = ChatGroupMessage.TYPE_TEXT;
            voiceDuration = null;
        }

        if ((content == null || content.trim().isEmpty()) && (imagePath == null || imagePath.trim().isEmpty())) {
            sendJson(session, Map.of(
                    "type", "error",
                    "message", "Message content or image cannot be empty"
            ));
            return;
        }

        // 持久化与扩散转交 GROUP_CHAT -> GROUP_FANOUT 异步链路:
        // GroupChatPersistenceConsumer 幂等落库后广播,发送线程不阻塞写库,实现削峰与解耦
        Map<String, Object> mqMsg = new HashMap<>();
        mqMsg.put("groupId", currentGroupId);
        mqMsg.put("senderId", senderId);
        mqMsg.put("sender", username);
        // 展示用昵称，随消息一起进 MQ，扩散时无需再查库；账户号仍是消息归属依据
        mqMsg.put("senderNickname", resolveNickname(session, username));
        mqMsg.put("content", content);
        mqMsg.put("imagePath", imagePath);
        mqMsg.put("msgType", msgType);
        mqMsg.put("voiceDuration", voiceDuration);
        mqMsg.put("clientId", clientId);
        mqMsg.put("ipRegion", ipRegionService.getByIp((String) session.getAttributes().get("ip")));

        // 序列化放在抢许可之前：序列化失败不该白占一个在途名额
        String mqBody;
        try {
            mqBody = objectMapper.writeValueAsString(mqMsg);
        } catch (Exception e) {
            log.error("序列化群聊持久化消息失败", e);
            sendError(session, clientId, WsErrorCode.SEND_FAILED, "消息发送失败，请重试", BUSY_RETRY_AFTER_MS);
            return;
        }

        try {
            mqSendGate.sendAsync(
                    MqChannel.GROUP_PERSIST,
                    RocketMQConfig.GROUP_CHAT_TOPIC + ":" + RocketMQConfig.TAG_MSG,
                    mqBody,
                    new SendCallback() {
                        @Override
                        public void onSuccess(SendResult sendResult) {
                        }
                        @Override
                        public void onException(Throwable e) {
                            log.error("发送群聊持久化消息到RocketMQ失败", e);
                        }
                    }
            );
        } catch (MqBusyException e) {
            // 群聊落库通道打满：回"服务繁忙"，群扇出通道不受影响
            log.warn("群聊消息被反压拒绝: groupId={}, inFlight={}/{}",
                    currentGroupId, e.getInFlight(), e.getPermits());
            sendError(session, clientId, WsErrorCode.SERVER_BUSY, "服务繁忙，请稍后重试", BUSY_RETRY_AFTER_MS);
        } catch (Exception e) {
            log.error("发送群聊持久化消息失败", e);
            sendError(session, clientId, WsErrorCode.SEND_FAILED, "消息发送失败，请重试", BUSY_RETRY_AFTER_MS);
        }
    }

    /** 错误帧：code 供前端区分可重试性，clientId 用于定位前端的乐观消息 */
    private void sendError(WebSocketSession session, Object clientId, String code,
                           String errorMessage, Integer retryAfterMs) throws IOException {
        Map<String, Object> error = new HashMap<>();
        error.put("type", "error");
        error.put("code", code);
        error.put("message", errorMessage);
        if (clientId != null) {
            error.put("clientId", clientId);
        }
        if (retryAfterMs != null) {
            error.put("retryAfterMs", retryAfterMs);
        }
        sendJson(session, error);
    }

    private void handleLeaveGroup(WebSocketSession session) throws IOException {
        String sessionId = session.getId();
        Long groupId = userCurrentGroup.remove(sessionId);
        if (groupId != null) {
            fanoutEngine.unregister(sessionId, groupChannel(groupId));
        }
    }

    /**
     * 召唤小悠。
     *
     * <p>顺序是「校验占位 → 回思考中 → 异步生成」：模型要 3~10 秒，
     * 若不先回一帧，用户会以为按钮没生效而连点，反过来把冷却打穿。</p>
     *
     * <p>群 ID 只取会话里的当前群，不接受客户端上报：否则任何登录用户都能
     * 对任意群发起召唤（消耗该群的额度，并把消息投到别人的群里）。</p>
     */
    private void handleSummonBot(WebSocketSession session, String username, Map<String, Object> payload)
            throws IOException {
        Object clientId = payload.get("clientId");
        Long groupId = userCurrentGroup.get(session.getId());
        if (groupId == null) {
            sendBotState(session, clientId, "rejected", "NOT_IN_GROUP", 0, "请先进入群聊");
            return;
        }

        GroupBotService.SummonVerdict verdict;
        try {
            verdict = groupBotService.summon(username, groupId);
        } catch (Exception e) {
            log.warn("[群小悠] 召唤校验失败 groupId={}, user={}: {}", groupId, username, e.getMessage());
            sendBotState(session, clientId, "rejected", "ERROR", 0, "暂时无法召唤，请稍后再试");
            return;
        }

        if (!verdict.accepted()) {
            sendBotState(session, clientId, "rejected", verdict.reason(),
                    verdict.retryAfterSeconds(), botRejectMessage(verdict));
            return;
        }

        sendBotState(session, clientId, "thinking", null, 0, null);
        try {
            groupBotService.generateAsync(groupId, username);
        } catch (Exception e) {
            // 线程池队列满会走到这里；不提示的话前端会永远停在「正在思考」
            log.warn("[群小悠] 提交生成任务失败 groupId={}: {}", groupId, e.getMessage());
            groupBotService.releaseSummonCooldown(groupId);
            sendBotState(session, clientId, "rejected", "BUSY", 5, "小悠正忙，请稍后再试");
        }
    }

    /** 召唤状态帧：只发给发起人，全群只看到最终那条消息 */
    private void sendBotState(WebSocketSession session, Object clientId, String state,
                              String reason, long retryAfterSeconds, String message) throws IOException {
        Map<String, Object> frame = new HashMap<>();
        frame.put("type", "bot_state");
        frame.put("state", state);
        if (reason != null) {
            frame.put("reason", reason);
        }
        if (retryAfterSeconds > 0) {
            frame.put("retryAfterSeconds", retryAfterSeconds);
        }
        if (message != null) {
            frame.put("message", message);
        }
        if (clientId != null) {
            frame.put("clientId", clientId);
        }
        sendJson(session, frame);
    }

    /** 把拒绝原因翻译成用户能看懂的一句话 */
    private String botRejectMessage(GroupBotService.SummonVerdict verdict) {
        return switch (String.valueOf(verdict.reason())) {
            case "NOT_MEMBER" -> "你不在这个群里";
            case "NOT_ENABLED" -> "群主还没有开启小悠";
            case "ROLE_DISABLED" -> "管理员已关闭该功能";
            case "BUSY" -> "小悠刚说过话，" + verdict.retryAfterSeconds() + " 秒后再试";
            default -> "暂时无法召唤小悠";
        };
    }

    @Override
    public String channel() {
        return "/wss/group-chat";
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        SessionRegistry.get().unregister(channel(), session);
        handleLeaveGroup(session);
        fanoutEngine.unregisterAll(session.getId());
        sessionUserMap.remove(session.getId());
    }

    private void sendJson(WebSocketSession session, Object message) throws IOException {
        String json = objectMapper.writeValueAsString(message);
        synchronized (session) {
            session.sendMessage(new TextMessage(json));
        }
    }

    /**
     * 取会话展示昵称：走昵称服务的本地缓存（TTL 60s），
     * 用户改名后无需重连，下一条群消息就会带上新昵称。
     */
    private String resolveNickname(WebSocketSession session, String username) {
        return nicknameService.of(username);
    }

    /** Jackson 反序列化 JSON number 可能得到 Integer，统一转 Long */
    private Long toLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).longValue();
        try { return Long.valueOf(value.toString()); } catch (NumberFormatException e) { return null; }
    }

    private Integer toInt(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).intValue();
        String text = value.toString().trim();
        if (text.isEmpty()) return null;
        try { return Integer.valueOf(text); } catch (NumberFormatException e) { return null; }
    }
}
