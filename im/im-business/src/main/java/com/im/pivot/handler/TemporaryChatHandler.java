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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 临时聊天 WebSocket 信令处理器
 */
@Component
@RequiredArgsConstructor
public class TemporaryChatHandler extends TextWebSocketHandler implements WsChannelMonitor {
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    private final SensitiveWordService sensitiveWordService;
    private final WorldFanoutEngine fanoutEngine;
    private final Map<String, ChatRoom> chatRooms = new ConcurrentHashMap<>();
    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private final Map<String, String> sessionToRoomMap = new ConcurrentHashMap<>();
    private final Map<String, String> sessionToUsernameMap = new ConcurrentHashMap<>();

    private static final String LOBBY_CHANNEL = "lts:lobby";

    private static String roomChannel(String roomName) {
        return "lts:room:" + roomName;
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

            // 点对点转发（语音信令等）：找到本节点的目标用户 session
            String targetUser = msg.getTargetUser();
            if (targetUser == null) return;
            for (Map.Entry<String, String> entry : sessionToUsernameMap.entrySet()) {
                if (targetUser.equals(entry.getValue())) {
                    WebSocketSession targetSession = sessions.get(entry.getKey());
                    if (targetSession != null && targetSession.isOpen()) {
                        fanoutEngine.sendTo(targetSession, new TextMessage(payload));
                    }
                    break;
                }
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
            // 首先读取消息类型
            JsonNode rootNode = objectMapper.readTree(message.getPayload());
            String type = rootNode.path("type").asText();

            switch (type) {
                case "VOICE_READY":
                    handleVoiceReady(session, objectMapper.readValue(message.getPayload(), VoiceReadyMessage.class));
                    break;
                case "VOICE_OFFER":
                    handleVoiceOffer(session, objectMapper.readValue(message.getPayload(), VoiceOfferMessage.class));
                    break;
                case "VOICE_ANSWER":
                    handleVoiceAnswer(session, objectMapper.readValue(message.getPayload(), VoiceAnswerMessage.class));
                    break;
                case "VOICE_ICE_CANDIDATE":
                    handleVoiceIceCandidate(session, objectMapper.readValue(message.getPayload(), VoiceIceCandidateMessage.class));
                    break;
                case "CREATE_ROOM":
                    handleCreateRoom(session, objectMapper.readValue(message.getPayload(), CreateRoomMessage.class));
                    break;
                case "JOIN_ROOM":
                    handleJoinRoom(session, objectMapper.readValue(message.getPayload(), JoinRoomMessage.class));
                    break;
                case "CHANGE_USERNAME":
                    handleChangeUsername(session, objectMapper.readValue(message.getPayload(), ChangeUsernameMessage.class));
                    break;
                case "SEND_MESSAGE":
                    handleSendMessage(session, objectMapper.readValue(message.getPayload(), ChatMessage.class));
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

        if (chatRooms.containsKey(roomName)) {
            throw new IllegalArgumentException("房间已存在");
        }

        ChatRoom newRoom = new ChatRoom(roomName);
        chatRooms.put(roomName, newRoom);

        joinRoom(session, roomName, username);
    }

    private void handleJoinRoom(WebSocketSession session, JoinRoomMessage message) throws IOException {
        String roomName = message.getRoomName();
        String username = message.getUsername();

        if (username == null || username.trim().isEmpty()) {
            throw new IllegalArgumentException("用户名不能为空");
        }

        ChatRoom room = chatRooms.get(roomName);
        if (room == null) {
            throw new IllegalArgumentException("房间不存在");
        }

        if (room.getUsers().contains(username)) {
            throw new IllegalArgumentException("用户名已存在");
        }

        if (room.getUserCount() >= 26) {
            throw new IllegalArgumentException("房间已满(最多26人)");
        }

        joinRoom(session, roomName, username);
    }

    private void joinRoom(WebSocketSession session, String roomName, String username) throws IOException {
        // 切换房间时先退出旧房间，避免同时订阅两个房间频道
        String currentRoom = sessionToRoomMap.get(session.getId());
        if (currentRoom != null && !currentRoom.equals(roomName)) {
            handleLeaveRoom(session);
        }

        sessions.put(session.getId(), session);
        sessionToRoomMap.put(session.getId(), roomName);
        sessionToUsernameMap.put(session.getId(), username);
        fanoutEngine.register(session, roomChannel(roomName));

        ChatRoom room = chatRooms.get(roomName);
        room.addUser(username);

        // 通知用户加入成功
        JoinSuccessMessage successMessage = new JoinSuccessMessage();
        successMessage.setRoomName(roomName);
        successMessage.setUsername(username);
        successMessage.setUsers(new ArrayList<>(room.getUsers()));
        sendJson(session, successMessage);

        // 广播新用户加入
        UserJoinMessage joinMessage = new UserJoinMessage();
        joinMessage.setUsername(username);
        joinMessage.setUsers(new ArrayList<>(room.getUsers()));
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

        ChatRoom room = chatRooms.get(roomName);
        if (room == null) {
            throw new IllegalArgumentException("房间不存在");
        }

        if (room.getUsers().contains(newUsername)) {
            throw new IllegalArgumentException("用户名已存在");
        }

        String oldUsername = sessionToUsernameMap.get(sessionId);
        room.changeUsername(oldUsername, newUsername);
        sessionToUsernameMap.put(sessionId, newUsername);

        // 广播用户名变更
        UsernameChangeMessage changeMessage = new UsernameChangeMessage();
        changeMessage.setOldUsername(oldUsername);
        changeMessage.setNewUsername(newUsername);
        changeMessage.setUsers(new ArrayList<>(room.getUsers()));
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

        ChatRoom room = chatRooms.get(roomName);
        String username = sessionToUsernameMap.get(sessionId);
        if (room != null && username != null) {
            // 同步块确保线程安全
            synchronized (room) {
                room.removeUser(username);

                // 广播用户离开
                UserLeaveMessage leaveMessage = new UserLeaveMessage();
                leaveMessage.setUsername(username);
                leaveMessage.setUsers(new ArrayList<>(room.getUsers()));
                broadcast(roomName, leaveMessage);

                // 只有在房间为空时才移除
                if (room.getUserCount() == 0) {
                    chatRooms.remove(roomName);
                }
            }
        }

        // 清理会话数据
        fanoutEngine.unregister(sessionId, roomChannel(roomName));
        sessionToRoomMap.remove(sessionId);
        sessionToUsernameMap.remove(sessionId);
        sessions.remove(sessionId);

        // 无论是否移除房间，都通知所有客户端更新房间列表
        notifyAllClientsAboutRoomList();
    }

    private void notifyAllClientsAboutRoomList() throws IOException {
        List<RoomInfo> roomInfos = chatRooms.values().stream()
                .map(room -> new RoomInfo(
                        room.getName(),
                        room.getUserCount(),
                        calculateRoomHeat(room.getUserCount())
                ))
                .collect(Collectors.toList());

        RoomListMessage roomListMessage = new RoomListMessage();
        roomListMessage.setRooms(roomInfos);

        // 广播给所有 lts 连接：lobby 频道，由扇出引擎异步发送
        fanoutEngine.broadcast(LOBBY_CHANNEL, objectMapper.writeValueAsString(roomListMessage));
    }



    private void handleListRooms(WebSocketSession session) throws IOException {
        List<RoomInfo> roomInfos = chatRooms.values().stream()
                .map(room -> new RoomInfo(
                        room.getName(),
                        room.getUserCount(),
                        calculateRoomHeat(room.getUserCount())
                ))
                .collect(Collectors.toList());

        RoomListMessage roomListMessage = new RoomListMessage();
        roomListMessage.setRooms(roomInfos);
        sendJson(session, roomListMessage);
    }

    private int calculateRoomHeat(int userCount) {
        // 简单的热度计算，可以根据需要调整
        return userCount * 10;
    }

    private void broadcast(String roomName, Object message) throws IOException {
        ChatRoom room = chatRooms.get(roomName);
        if (room == null) return;

        String jsonMessage = objectMapper.writeValueAsString(message);
        // 本地广播：只投递给 lts:room:{roomName} 频道的连接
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
            // 确保会话从所有频道移除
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

    private void sendToUser(String targetUsername, Object message) throws IOException {
        String jsonMessage = objectMapper.writeValueAsString(message);
        TextMessage textMessage = new TextMessage(jsonMessage);

        // 本地查找并发送（走有界队列，避免直接阻塞当前处理线程）
        boolean found = false;
        for (Map.Entry<String, String> entry : sessionToUsernameMap.entrySet()) {
            if (entry.getValue().equals(targetUsername)) {
                WebSocketSession targetSession = sessions.get(entry.getKey());
                if (targetSession != null && targetSession.isOpen()) {
                    fanoutEngine.sendTo(targetSession, textMessage);
                }
                found = true;
                break;
            }
        }
        // 如果本地没找到，通过Redis转发
        if (!found) {
            redisMessagePublisher.publishToUser("temporary_chat", targetUsername, jsonMessage);
        }
    }

    @Override
    public String channel() {
        return "/wss/lts-chat";
    }
}