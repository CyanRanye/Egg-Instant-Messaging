package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.RocketMQConfig;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.entity.Group;
import com.im.pivot.repository.GroupRepository;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.SensitiveWordService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendCallback;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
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
    private final RocketMQTemplate rocketMQTemplate;
    private final IpRegionService ipRegionService;
    private final SensitiveWordService sensitiveWordService;

    // 存储群聊会话: key是群ID，value是该群聊的会话集合
    private final Map<Long, Set<WebSocketSession>> groupSessions = new ConcurrentHashMap<>();
    // 存储用户当前所在的群聊: key是sessionId，value是群ID
    private final Map<String, Long> userCurrentGroup = new ConcurrentHashMap<>();
    // 存储用户名: key是sessionId，value是用户名
    private final Map<String, String> sessionUserMap = new ConcurrentHashMap<>();

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        SessionRegistry.get().register(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username != null) {
            sessionUserMap.put(session.getId(), username);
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
                        session.sendMessage(new TextMessage(objectMapper.writeValueAsString(Map.of(
                                "type", "error",
                                "message", "Missing groupId"
                        ))));
                        return;
                    }
                    handleJoinGroup(session, username, joinGroupId);
                    break;
                case "message":
                    handleGroupMessage(session, username, payload);
                    break;
                case "leave":
                    handleLeaveGroup(session);
                    break;
            }
        } catch (Exception e) {
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(Map.of(
                    "type", "error",
                    "message", "Invalid message format"
            ))));
        }
    }

    private void handleJoinGroup(WebSocketSession session, String username, Long groupId) throws IOException {
        // 验证用户是否是该群成员
        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent() || !groupOpt.get().getMembers().contains(username)) {
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(Map.of(
                    "type", "error",
                    "message", "You are not a member of this group or group does not exist"
            ))));
            return;
        }

        // 离开之前的群聊
        handleLeaveGroup(session);

        // 加入新群聊
        groupSessions.computeIfAbsent(groupId, k -> Collections.synchronizedSet(new HashSet<>())).add(session);
        userCurrentGroup.put(session.getId(), groupId);

        // 发送加入成功消息
        session.sendMessage(new TextMessage(objectMapper.writeValueAsString(Map.of(
                "type", "joined",
                "groupId", groupId
        ))));
    }

    private void handleGroupMessage(WebSocketSession session, String username, Map<String, Object> payload) throws IOException {
        Long currentGroupId = userCurrentGroup.get(session.getId());
        if (currentGroupId == null) {
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(Map.of(
                    "type", "error",
                    "message", "You are not in any group"
            ))));
            return;
        }

        String content = (String) payload.get("content");
        // 敏感词过滤（打码后再走持久化/扩散链路）
        if (content != null) {
            content = sensitiveWordService.filter(content);
        }
        String imagePath = (String) payload.get("imagePath");
        // 前端传来的 senderId
        Long senderId = toLong(payload.get("senderId"));

        if ((content == null || content.trim().isEmpty()) && (imagePath == null || imagePath.trim().isEmpty())) {
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(Map.of(
                    "type", "error",
                    "message", "Message content or image cannot be empty"
            ))));
            return;
        }

        if (senderId == null) {
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(Map.of(
                    "type", "error",
                    "message", "Missing senderId"
            ))));
            return;
        }

        // 持久化与扩散转交 GROUP_CHAT -> GROUP_FANOUT 异步链路:
        // GroupChatPersistenceConsumer 幂等落库后广播,发送线程不再阻塞写库,实现削峰与解耦
        Map<String, Object> mqMsg = new HashMap<>();
        mqMsg.put("groupId", currentGroupId);
        mqMsg.put("senderId", senderId);
        mqMsg.put("sender", username);
        mqMsg.put("content", content);
        mqMsg.put("imagePath", imagePath);
        mqMsg.put("clientId", payload.get("clientId"));
        mqMsg.put("ipRegion", ipRegionService.getByIp((String) session.getAttributes().get("ip")));

        try {
            String mqBody = objectMapper.writeValueAsString(mqMsg);
            rocketMQTemplate.asyncSend(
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
        } catch (Exception e) {
            log.error("序列化群聊持久化消息失败", e);
        }
    }

    private void handleLeaveGroup(WebSocketSession session) throws IOException {
        String sessionId = session.getId();
        Long groupId = userCurrentGroup.get(sessionId);
        if (groupId != null) {
            Set<WebSocketSession> sessions = groupSessions.get(groupId);
            if (sessions != null) {
                sessions.remove(session);
                if (sessions.isEmpty()) {
                    groupSessions.remove(groupId);
                }
            }
            userCurrentGroup.remove(sessionId);
        }
    }

    public Map<Long, Set<WebSocketSession>> getGroupSessions() {
        return groupSessions;
    }

    @Override
    public String channel() {
        return "/wss/group-chat";
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        SessionRegistry.get().unregister(channel(), session);
        handleLeaveGroup(session);
        sessionUserMap.remove(session.getId());
    }

    /** Jackson 反序列化 JSON number 可能得到 Integer，统一转 Long */
    private Long toLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).longValue();
        try { return Long.valueOf(value.toString()); } catch (NumberFormatException e) { return null; }
    }
}
