package com.im.pivot.monitor;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * WebSocket 真实连接注册中心
 * 各端点 handler 在握手建立/关闭时调用 {@link #register}/{@link #unregister}，
 * 本中心按 channel + sessionId 统一登记，得到不受账号去重、业务状态影响的真实连接数
 * 直播通道额外维护角色（host/audience）用于细分主播与观众
 * 通过静态持有 {@link #get()} 获取，便于手工 new 的 handler（如匿名聊天）访问
 */
@Component
public class SessionRegistry {
    private static SessionRegistry instance;
    private final Map<String, Map<String, WebSocketSession>> channels = new ConcurrentHashMap<>();
    /** key: channel/sessionId -> "host"/"audience"，仅直播使用 */
    private final Map<String, String> roles = new ConcurrentHashMap<>();

    public SessionRegistry() {
        instance = this;
        for (String c : LABELS.keySet()) {
            channels.put(c, new ConcurrentHashMap<>());
        }
    }

    public static SessionRegistry get() {
        return instance;
    }

    /** 握手建立：按 sessionId 登记一条真实连接 */
    public void register(String channel, WebSocketSession session) {
        if (channel == null || session == null || session.getId() == null) return;
        channels.computeIfAbsent(channel, k -> new ConcurrentHashMap<>()).put(session.getId(), session);
    }

    /** 连接关闭：移除真实连接并清理角色 */
    public void unregister(String channel, WebSocketSession session) {
        if (channel == null || session == null) return;
        Map<String, WebSocketSession> m = channels.get(channel);
        if (m != null) m.remove(session.getId());
        if (session.getId() != null) roles.remove(roleKey(channel, session.getId()));
    }

    /** 更新某连接的直播角色；role 为 null 表示清空 */
    public void setRole(String channel, String sessionId, String role) {
        if (channel == null || sessionId == null) return;
        if (role == null) {
            roles.remove(roleKey(channel, sessionId));
        } else {
            roles.put(roleKey(channel, sessionId), role);
        }
    }

    private static String roleKey(String channel, String sessionId) {
        return channel + "/" + sessionId;
    }

    /** 汇总所有通道真实连接数（直播附主播/观众细分） */
    public Map<String, Object> report() {
        List<Map<String, Object>> endpoints = new ArrayList<>();
        int total = 0;
        for (Map.Entry<String, String> entry : LABELS.entrySet()) {
            String channel = entry.getKey();
            int count = channels.getOrDefault(channel, Collections.emptyMap()).size();
            Map<String, Object> e = new HashMap<>();
            e.put("channel", channel);
            e.put("label", entry.getValue());
            e.put("count", count);
            if (channel.equals(LIVE_STREAM_CHANNEL)) {
                int host = 0;
                int audience = 0;
                for (Map.Entry<String, String> r : roles.entrySet()) {
                    if (!r.getKey().startsWith(channel + "/")) continue;
                    if ("host".equals(r.getValue())) host++;
                    else if ("audience".equals(r.getValue())) audience++;
                }
                e.put("host", host);
                e.put("audience", audience);
            }
            endpoints.add(e);
            total += count;
        }
        Map<String, Object> result = new HashMap<>();
        result.put("endpoints", endpoints);
        result.put("total", total);
        result.put("timestamp", new Date());
        return result;
    }

    private static final String LIVE_STREAM_CHANNEL = "/wss/live-stream";

    private static final Map<String, String> LABELS = new LinkedHashMap<>(Map.ofEntries(
            Map.entry("/wss/chat", "世界频道"),
            Map.entry("/wss/private-chat", "私聊"),
            Map.entry("/wss/group-chat", "群聊"),
            Map.entry("/wss/anonymous-chat", "匿名匹配"),
            Map.entry("/wss/lts-chat", "聊天室"),
            Map.entry("/wss/voice-chat", "语音通话"),
            Map.entry("/wss/location-share", "位置共享"),
            Map.entry("/wss/live-stream", "直播"),
            Map.entry("/wss/remote-control", "远程控屏")
    ));
}