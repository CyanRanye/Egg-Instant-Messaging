package com.im.pivot.monitor;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * WebSocket 真实连接注册中心
 * 各端点 handler 在握手建立/关闭时调用 {@link #register}/{@link #unregister}，
 * 本中心按 channel + sessionId 统一登记，得到不受账号去重、业务状态影响的真实连接数
 * 直播通道额外维护角色（host/audience）用于细分主播与观众
 * 通过静态持有 {@link #get()} 获取，handler 无需注入即可访问
 */
@Component
public class SessionRegistry {
    private static SessionRegistry instance;
    private final Map<String, Map<String, WebSocketSession>> channels = new ConcurrentHashMap<>();
    /** key: channel/sessionId -> "host"/"audience"，仅直播使用 */
    private final Map<String, String> roles = new ConcurrentHashMap<>();
    /** username -> 该账号在本节点的全部 sessionId（顶号时按账号一次性摘除） */
    private final Map<String, Set<String>> userSessions = new ConcurrentHashMap<>();
    /** sessionId -> session，供按账号踢人时反查，避免遍历所有 channel */
    private final Map<String, WebSocketSession> sessionIndex = new ConcurrentHashMap<>();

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
        sessionIndex.put(session.getId(), session);
        String username = usernameOf(session);
        if (username != null) {
            userSessions.computeIfAbsent(username, k -> ConcurrentHashMap.newKeySet()).add(session.getId());
        }
    }

    /** 连接关闭：移除真实连接并清理角色 */
    public void unregister(String channel, WebSocketSession session) {
        if (channel == null || session == null) return;
        Map<String, WebSocketSession> m = channels.get(channel);
        if (m != null) m.remove(session.getId());
        if (session.getId() != null) {
            roles.remove(roleKey(channel, session.getId()));
            sessionIndex.remove(session.getId());
            String username = usernameOf(session);
            if (username != null) {
                Set<String> ids = userSessions.get(username);
                if (ids != null) {
                    ids.remove(session.getId());
                    if (ids.isEmpty()) userSessions.remove(username, ids);
                }
            }
        }
    }

    /**
     * 踢掉某个账号在本节点的全部连接（顶号）。
     *
     * <p>先发一帧 {@code {"type":"kick"}} 让前端有机会提示，再以 NORMAL 关闭。
     * 前端即便没处理这一帧，{@code onclose} 也能感知断开。</p>
     *
     * @return 被关闭的连接数
     */
    public int kickUser(String username, String reason) {
        if (username == null) return 0;
        Set<String> ids = userSessions.remove(username);
        if (ids == null || ids.isEmpty()) return 0;
        return closeSessions(ids, true, reason);
    }

    /**
     * 登出：关闭该账号在本节点的全部连接。
     *
     * <p>与 {@link #kickUser} 的区别是<b>不发 kick 帧</b>——主动登出不应触发前端
     * 「异地登录 / 被顶号」提示；同时先摘除通道登记，保证监控接口立刻归零，
     * 不依赖关闭回调的时序。</p>
     *
     * @return 被关闭的连接数
     */
    public int closeUserSessions(String username) {
        if (username == null) return 0;
        Set<String> ids = userSessions.remove(username);
        if (ids == null || ids.isEmpty()) return 0;
        return closeSessions(ids, false, "logout");
    }

    /** 关闭一批 sessionId：先摘登记，再关闭连接（关闭回调里重复摘除是幂等的） */
    private int closeSessions(Set<String> ids, boolean sendKick, String reason) {
        int closed = 0;
        for (String sessionId : ids) {
            WebSocketSession session = sessionIndex.remove(sessionId);
            removeSessionFromChannels(sessionId);
            if (session == null) continue;
            try {
                synchronized (session) {
                    if (session.isOpen()) {
                        if (sendKick) {
                            session.sendMessage(new TextMessage(
                                    "{\"type\":\"kick\",\"reason\":\"" + reason + "\"}"));
                        }
                        session.close(CloseStatus.NORMAL.withReason(reason));
                    }
                }
                closed++;
            } catch (Exception e) {
                // 连接可能已在关闭中，忽略即可
            }
        }
        return closed;
    }

    /** 把 sessionId 从所有通道与角色表中立即摘除，避免监控看板残留幽灵连接 */
    private void removeSessionFromChannels(String sessionId) {
        for (Map.Entry<String, Map<String, WebSocketSession>> entry : channels.entrySet()) {
            entry.getValue().remove(sessionId);
            roles.remove(roleKey(entry.getKey(), sessionId));
        }
    }

    /** 某账号在本节点的在线连接数 */
    public int countUserSessions(String username) {
        Set<String> ids = username == null ? null : userSessions.get(username);
        return ids == null ? 0 : ids.size();
    }

    /**
     * 本节点在线账号数（按 username 去重，同一账号多端 / 多页签只算一个）。
     *
     * <p>用于后台仪表盘。多节点部署时这只是单节点的值——跨节点准确值需要额外的
     * 全局结构维护，而在线人数已不作为对外功能。</p>
     */
    public int onlineUserCount() {
        return userSessions.size();
    }

    private static String usernameOf(WebSocketSession session) {
        Object username = session.getAttributes().get("username");
        return username == null ? null : username.toString();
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
            Map<String, WebSocketSession> sessions =
                    channels.getOrDefault(channel, Collections.emptyMap());
            int count = 0;
            /**
             * 只统计仍 open 的连接；关闭回调丢失（网络断开、容器未回调、回调抛异常）时
             * 顺手摘除，避免监控看板出现永远不消失的幽灵连接
             */
            for (Iterator<Map.Entry<String, WebSocketSession>> it = sessions.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<String, WebSocketSession> current = it.next();
                WebSocketSession session = current.getValue();
                if (session != null && session.isOpen()) {
                    count++;
                } else {
                    it.remove();
                    sessionIndex.remove(current.getKey());
                    roles.remove(roleKey(channel, current.getKey()));
                }
            }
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
            Map.entry("/wss/remote-control", "远程控屏"),
            Map.entry("/wss/secret-chat", "密聊")
    ));
}