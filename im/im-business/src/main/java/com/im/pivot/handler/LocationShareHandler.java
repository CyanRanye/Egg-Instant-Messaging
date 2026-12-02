package com.im.pivot.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.monitor.WsChannelMonitor;
import com.im.pivot.monitor.SessionRegistry;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 位置共享处理器
 */
@Slf4j
@Component
public class LocationShareHandler extends TextWebSocketHandler implements WsChannelMonitor {
    private static final String BAIDU_IP_LOCATION_URL = "https://api.map.baidu.com/location/ip";
    private static final String BAIDU_REVERSE_GEO_URL = "https://api.map.baidu.com/reverse_geocoding/v3";

    @Value("${baidu.ak}")
    private String serverAk;
    private static final long SHARE_UPDATE_INTERVAL = 5 * 60 * 1000; // 5分钟

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final RedisMessagePublisher redisMessagePublisher;
    private final RedisMessageSubscriber redisMessageSubscriber;
    private final NicknameService nicknameService;

    // 存储所有活跃的WebSocket会话
    private final Map<String, WebSocketSession> activeSessions = new ConcurrentHashMap<>();
    // 存储位置共享请求
    private final Map<String, String> shareRequests = new ConcurrentHashMap<>();
    // 存储活跃的位置共享会话
    private final Map<String, Set<String>> activeShares = new ConcurrentHashMap<>();
    // 存储用户最后的位置
    private final Map<String, LocationData> lastLocations = new ConcurrentHashMap<>();
    // 存储用户是否已初始化定位
    private final Map<String, Boolean> initializedUsers = new ConcurrentHashMap<>();

    // 定时任务执行器（使用虚拟线程）
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1,
            Thread.ofVirtual().name("location-share-", 0).factory());

    public LocationShareHandler(RedisMessagePublisher redisMessagePublisher,
                                 RedisMessageSubscriber redisMessageSubscriber,
                                 NicknameService nicknameService) {
        this.redisMessagePublisher = redisMessagePublisher;
        this.redisMessageSubscriber = redisMessageSubscriber;
        this.nicknameService = nicknameService;
        // 启动定时位置更新任务，只更新共享中的用户
        scheduler.scheduleAtFixedRate(this::updateSharedLocations, SHARE_UPDATE_INTERVAL, SHARE_UPDATE_INTERVAL, TimeUnit.MILLISECONDS);
    }

    @PostConstruct
    public void registerCrossNodeHandler() {
        redisMessageSubscriber.registerHandler("location_share", (msg, raw) -> {
            String targetUser = msg.getTargetUser();
            String payload = msg.getMessagePayload();
            if (targetUser == null || payload == null) return;
            WebSocketSession session = activeSessions.get(targetUser);
            if (session != null && session.isOpen()) {
                try {
                    synchronized (session) {
                        session.sendMessage(new TextMessage(payload));
                    }
                } catch (IOException ignored) {}
            }
        });
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        SessionRegistry.get().register(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username == null) {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason("未认证"));
            return;
        }

        activeSessions.put(username, session);

        // 首次连接时获取一次定位
        if (!initializedUsers.containsKey(username)) {
            updateUserLocation(username);
            initializedUsers.put(username, true);
        }

        // 发送欢迎消息
        sendMessage(session, createSystemMessage("位置共享服务已连接"));
    }

    // 只更新共享中的用户位置
    private void updateSharedLocations() {
        Set<String> usersToUpdate = new HashSet<>();

        // 收集所有正在共享的用户
        activeShares.forEach((user, sharedWith) -> {
            usersToUpdate.add(user);
            usersToUpdate.addAll(sharedWith);
        });

        // 更新这些用户的位置
        usersToUpdate.forEach(username -> {
            if (activeSessions.containsKey(username)) {
                updateUserLocation(username);
            }
        });
    }

    // 更新单个用户位置
    private void updateUserLocation(String username) {
        try {
            LocationData location = getLocationByIP(username);
            if (location != null) {
                lastLocations.put(username, location);

                // 如果该用户有活跃的共享会话，则转发位置更新
                Set<String> shares = activeShares.get(username);
                if (shares != null) {
                    for (String shareWith : shares) {
                        if (activeSessions.containsKey(shareWith)) {
                            sendLocationUpdate(shareWith, username, location);
                        }
                    }
                }

                // 通知用户自己位置已更新
                if (activeSessions.containsKey(username)) {
                    sendLocationUpdate(username, username, location);
                }
            }
        } catch (Exception e) {
            System.err.println("更新用户 " + username + " 位置失败: " + e.getMessage());
            if (activeSessions.containsKey(username)) {
                sendError(activeSessions.get(username), "位置更新失败: " + e.getMessage());
            }
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String username = (String) session.getAttributes().get("username");
        if (username == null) {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason("未认证"));
            return;
        }

        try {
            Map<String, Object> payload = objectMapper.readValue(message.getPayload(), Map.class);
            String type = (String) payload.get("type");

            switch (type) {
                case "request_share":
                    handleShareRequest(username, payload);
                    break;
                case "respond_share":
                    handleShareResponse(username, payload);
                    break;
                case "update_location":
                    handleLocationUpdate(username, payload);
                    break;
                case "end_share":
                    handleEndShare(username, payload);
                    break;
                default:
                    sendError(session, "未知的消息类型");
            }
        } catch (Exception e) {
            sendError(session, "消息处理失败: " + e.getMessage());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        SessionRegistry.get().unregister(channel(), session);
        String username = (String) session.getAttributes().get("username");
        if (username == null) return;

        activeSessions.remove(username);
        initializedUsers.remove(username);
        // 清理所有与该用户相关的位置共享
        cleanupUserShares(username);
    }

    private void handleShareRequest(String fromUser, Map<String, Object> payload) {
        String toUser = (String) payload.get("toUser");
        if (toUser == null || toUser.isBlank()) {
            sendError(activeSessions.get(fromUser), "共享对象不能为空");
            return;
        }
        if (toUser.equals(fromUser)) {
            sendError(activeSessions.get(fromUser), "不能与自己共享位置");
            return;
        }
        // 双方都必须停留在位置共享页面（即持有 /wss/location-share 连接）才能发起邀请。
        // 仅"在线"不够：不在本页时无法确认共享请求，也会让发起方误以为已送达。
        WebSocketSession targetSession = activeSessions.get(toUser);
        if (targetSession == null || !targetSession.isOpen()) {
            sendError(activeSessions.get(fromUser),
                    nicknameService.of(toUser) + " 当前不在位置共享页面，无法发起共享");
            return;
        }

        shareRequests.put(toUser, fromUser);

        // 发送请求给目标用户
        Map<String, Object> requestMsg = new HashMap<>();
        requestMsg.put("type", "share_request");
        requestMsg.put("fromUser", fromUser);
        requestMsg.put("fromUserNickname", nicknameService.of(fromUser));
        requestMsg.put("time", System.currentTimeMillis());

        sendToUser(toUser, requestMsg);
        sendMessage(activeSessions.get(fromUser), createSystemMessage("位置共享请求已发送给 " + nicknameService.of(toUser)));
    }

    private void handleShareResponse(String respondingUser, Map<String, Object> payload) {
        Boolean accept = (Boolean) payload.get("accept");
        String fromUser = shareRequests.get(respondingUser);

        if (fromUser == null) {
            sendError(activeSessions.get(respondingUser), "没有待处理的位置共享请求");
            return;
        }

        shareRequests.remove(respondingUser);

        // 邀请方在等待期间可能已经离开共享页面，此时不能再建立共享会话。
        WebSocketSession requesterSession = activeSessions.get(fromUser);
        if (requesterSession == null || !requesterSession.isOpen()) {
            sendError(activeSessions.get(respondingUser),
                    nicknameService.of(fromUser) + " 已离开位置共享页面，共享请求已失效");
            return;
        }

        if (accept) {
            // 双方都接受，建立共享会话
            activeShares.computeIfAbsent(fromUser, k -> new HashSet<>()).add(respondingUser);
            activeShares.computeIfAbsent(respondingUser, k -> new HashSet<>()).add(fromUser);

            // 通知双方
            Map<String, Object> acceptMsg = new HashMap<>();
            acceptMsg.put("type", "share_started");
            acceptMsg.put("withUser", respondingUser);
            sendToUser(fromUser, acceptMsg);

            acceptMsg.put("withUser", fromUser);
            sendToUser(respondingUser, acceptMsg);

            // 立即发送当前位置
            if (lastLocations.containsKey(fromUser)) {
                sendLocationUpdate(respondingUser, fromUser, lastLocations.get(fromUser));
            }
            if (lastLocations.containsKey(respondingUser)) {
                sendLocationUpdate(fromUser, respondingUser, lastLocations.get(respondingUser));
            }

            // 立即触发一次位置更新
            updateUserLocation(fromUser);
            updateUserLocation(respondingUser);
        } else {
            // 拒绝请求
            Map<String, Object> rejectMsg = new HashMap<>();
            rejectMsg.put("type", "share_rejected");
            rejectMsg.put("fromUser", respondingUser);
            rejectMsg.put("fromUserNickname", nicknameService.of(respondingUser));
            sendToUser(fromUser, rejectMsg);

            sendToUser(respondingUser, createSystemMessage("已拒绝 " + nicknameService.of(fromUser) + " 的位置共享请求"));
        }
    }

    private void handleLocationUpdate(String username, Map<String, Object> payload) {
        LocationData location = new LocationData();
        location.setLatitude((Double) payload.get("latitude"));
        location.setLongitude((Double) payload.get("longitude"));
        location.setTimestamp(System.currentTimeMillis());

        lastLocations.put(username, location);

        // 如果该用户有活跃的共享会话，则转发位置更新
        Set<String> shares = activeShares.get(username);
        if (shares != null) {
            for (String shareWith : shares) {
                if (activeSessions.containsKey(shareWith)) {
                    sendLocationUpdate(shareWith, username, location);
                }
            }
        }
    }

    private void handleEndShare(String username, Map<String, Object> payload) {
        String withUser = (String) payload.get("withUser");

        if (!activeShares.containsKey(username) || !activeShares.get(username).contains(withUser)) {
            sendError(activeSessions.get(username), "没有与 " + withUser + " 的活跃共享会话");
            return;
        }

        // 移除共享关系
        activeShares.get(username).remove(withUser);
        if (activeShares.get(username).isEmpty()) {
            activeShares.remove(username);
        }

        activeShares.get(withUser).remove(username);
        if (activeShares.get(withUser).isEmpty()) {
            activeShares.remove(withUser);
        }

        // 通知双方
        Map<String, Object> endMsg = new HashMap<>();
        endMsg.put("type", "share_ended");
        endMsg.put("withUser", withUser);

        if (activeSessions.containsKey(username)) {
            sendMessage(activeSessions.get(username), endMsg);
        }
        if (activeSessions.containsKey(withUser)) {
            sendMessage(activeSessions.get(withUser), endMsg);
        }
    }

    private void sendLocationUpdate(String toUser, String fromUser, LocationData location) {
        Map<String, Object> locationMsg = new HashMap<>();
        locationMsg.put("type", "location_update");
        locationMsg.put("fromUser", fromUser);
        locationMsg.put("fromUserNickname", nicknameService.of(fromUser));
        locationMsg.put("latitude", location.getLatitude());
        locationMsg.put("longitude", location.getLongitude());
        locationMsg.put("address", location.getAddress());
        locationMsg.put("timestamp", location.getTimestamp());

        sendToUser(toUser, locationMsg);
    }

    private LocationData getLocationByIP(String username) throws IOException {
        String urlStr = BAIDU_IP_LOCATION_URL + "?ak=" + serverAk + "&coor=bd09ll";

        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("GET");

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
            StringBuilder response = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                response.append(line);
            }

            Map<String, Object> responseMap = objectMapper.readValue(response.toString(), Map.class);
            if (responseMap.get("status").equals(0)) {
                Map<String, Object> content = (Map<String, Object>) responseMap.get("content");
                Map<String, Object> point = (Map<String, Object>) content.get("point");

                LocationData location = new LocationData();
                location.setLatitude(Double.parseDouble(point.get("y").toString()));
                location.setLongitude(Double.parseDouble(point.get("x").toString()));
                location.setTimestamp(System.currentTimeMillis());

                // 获取逆地理编码信息
                String address = getReverseGeo(location.getLatitude(), location.getLongitude());
                location.setAddress(address);

                return location;
            }
        }
        return null;
    }

    private String getReverseGeo(double latitude, double longitude) throws IOException {
        String urlStr = BAIDU_REVERSE_GEO_URL + "?ak=" + serverAk +
                "&output=json&coordtype=bd09ll&location=" +
                latitude + "," + longitude;

        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("GET");

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
            StringBuilder response = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                response.append(line);
            }

            Map<String, Object> responseMap = objectMapper.readValue(response.toString(), Map.class);
            if (responseMap.get("status").equals(0)) {
                Map<String, Object> result = (Map<String, Object>) responseMap.get("result");
                return (String) result.get("formatted_address");
            }
        }
        return "未知位置";
    }

    private void cleanupUserShares(String username) {
        // 清理该用户的所有共享请求
        shareRequests.values().removeIf(username::equals);

        // 清理该用户的活跃共享
        Set<String> shares = activeShares.remove(username);
        if (shares != null) {
            for (String shareWith : shares) {
                Set<String> otherShares = activeShares.get(shareWith);
                if (otherShares != null) {
                    otherShares.remove(username);
                    if (otherShares.isEmpty()) {
                        activeShares.remove(shareWith);
                    }

                    // 通知对方共享已结束
                    Map<String, Object> endMsg = new HashMap<>();
                    endMsg.put("type", "share_ended");
                    endMsg.put("withUser", username);
                    endMsg.put("reason", "对方已离线");
                    sendToUser(shareWith, endMsg);
                }
            }
        }
    }

    private void sendMessage(WebSocketSession session, Object message) {
        if (session == null) return;
        try {
            if (session.isOpen()) {
                session.sendMessage(new TextMessage(objectMapper.writeValueAsString(message)));
            }
        } catch (IOException e) {
            System.err.println("发送WebSocket消息失败: " + e.getMessage());
        }
    }

    private void sendToUser(String username, Object message) {
        String json;
        try {
            json = objectMapper.writeValueAsString(message);
        } catch (IOException e) {
            return;
        }
        WebSocketSession session = activeSessions.get(username);
        if (session != null && session.isOpen()) {
            try {
                synchronized (session) {
                    session.sendMessage(new TextMessage(json));
                }
            } catch (IOException ignored) {}
        }
        redisMessagePublisher.publishToUser("location_share", username, json);
    }

    private void sendError(WebSocketSession session, String error) {
        Map<String, Object> msg = createSystemMessage("错误: " + error);
        // 显式标记错误，前端可据此用红色状态提示（Web 端读取 isError）。
        msg.put("isError", true);
        sendMessage(session, msg);
    }

    private Map<String, Object> createSystemMessage(String content) {
        Map<String, Object> msg = new HashMap<>();
        msg.put("type", "system");
        msg.put("content", content);
        msg.put("time", System.currentTimeMillis());
        return msg;
    }

    @Override
    public String channel() {
        return "/wss/location-share";
    }

    private static class LocationData {
        private double latitude;
        private double longitude;
        private String address;
        private long timestamp;

        public double getLatitude() { return latitude; }
        public void setLatitude(double latitude) { this.latitude = latitude; }
        public double getLongitude() { return longitude; }
        public void setLongitude(double longitude) { this.longitude = longitude; }
        public String getAddress() { return address; }
        public void setAddress(String address) { this.address = address; }
        public long getTimestamp() { return timestamp; }
        public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
    }
}