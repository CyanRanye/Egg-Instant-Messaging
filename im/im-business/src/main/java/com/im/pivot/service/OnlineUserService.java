package com.im.pivot.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 在线用户服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OnlineUserService {
    private static final String ONLINE_USERS_SET = "online:users";
    private static final String USER_ONLINE_PREFIX = "user:online:";
    private static final String USER_KICK_PREFIX = "user:kick:";

    // 心跳超时时间（秒）。前端每30秒发一次心跳，TTL设为150秒（2.5分钟）
    // 确保即使连续丢失几次心跳也不会立即掉线
    private static final long HEARTBEAT_TTL_SECONDS = 150;

    // 顶号通知标记的TTL（秒），新设备登录后旧设备有30秒时间检测到被顶号
    private static final long KICK_TTL_SECONDS = 30;
    private final RedisTemplate<String, Object> redisTemplate;
    private final EimTokenService eimTokenService;
    private final UserNodeRegistry userNodeRegistry;

    /**
     * 用户上线（登录时调用）
     * 同时处理顶号检测：如果用户已在线，设置踢下线标记
     * @param username 用户名
     * @param deviceId 设备ID
     * @return true=该用户之前已在线（发生顶号）, false=新上线
     */
    public boolean userOnline(String username, String deviceId) {
        String onlineKey = USER_ONLINE_PREFIX + username;

        // 检测用户是否已在线（顶号检测）
        boolean alreadyOnline = Boolean.TRUE.equals(redisTemplate.hasKey(onlineKey));

        if (alreadyOnline) {
            // 获取旧设备ID，设置踢下线标记
            String oldDeviceId = (String) redisTemplate.opsForValue().get(onlineKey);
            if (oldDeviceId != null) {
                String kickKey = USER_KICK_PREFIX + username;
                redisTemplate.opsForValue().set(kickKey, oldDeviceId, KICK_TTL_SECONDS, TimeUnit.SECONDS);
            }
            // 被顶号的旧设备 token 立即失效（无法再续期），新登录成功后由调用方写入新 token
            eimTokenService.invalidate(username);
        }

        // 写入新设备在线信息
        redisTemplate.opsForValue().set(onlineKey, deviceId, HEARTBEAT_TTL_SECONDS, TimeUnit.SECONDS);
        redisTemplate.opsForSet().add(ONLINE_USERS_SET, username);

        return alreadyOnline;
    }

    /**
     * 刷新心跳（延长TTL）
     * 前端每30秒调用一次，无需任何数据库操作
     */
    public void refreshHeartbeat(String username) {
        String onlineKey = USER_ONLINE_PREFIX + username;
        if (Boolean.TRUE.equals(redisTemplate.hasKey(onlineKey))) {
            // 仅刷新TTL，不修改数据
            redisTemplate.expire(onlineKey, HEARTBEAT_TTL_SECONDS, TimeUnit.SECONDS);
            // 确保仍在在线集合中（防止因某些异常被移除）
            redisTemplate.opsForSet().add(ONLINE_USERS_SET, username);
        }
        // 同步续期私聊路由表的节点 TTL
        userNodeRegistry.refresh(username);
    }

    /**
     * 用户下线
     */
    public void userOffline(String username) {
        String onlineKey = USER_ONLINE_PREFIX + username;
        redisTemplate.delete(onlineKey);
        redisTemplate.opsForSet().remove(ONLINE_USERS_SET, username);
        // 同时清理可能的踢下线标记
        String kickKey = USER_KICK_PREFIX + username;
        redisTemplate.delete(kickKey);
    }

    /**
     * 检查用户是否在线
     */
    public boolean isUserOnline(String username) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(USER_ONLINE_PREFIX + username));
    }

    /**
     * 获取当前在线人数
     * 先清理 SET 中已过期的成员，再返回准确计数
     */
    public long getOnlineCount() {
        cleanExpiredMembers();
        Long count = redisTemplate.opsForSet().size(ONLINE_USERS_SET);
        return count != null ? count : 0;
    }

    /**
     * 定时清理 online:users SET 中已过期的成员
     * 每分钟执行一次，确保用户异常断开（关闭浏览器/桌面端）后，
     * 在线人数能在心跳TTL过期后及时减少
     */
    @Scheduled(fixedRate = 60000)
    public void cleanExpiredMembers() {
        try {
            Set<Object> members = redisTemplate.opsForSet().members(ONLINE_USERS_SET);
            if (members == null || members.isEmpty()) {
                return;
            }
            int removedCount = 0;
            for (Object member : members) {
                String username = member.toString();
                if (!isUserOnline(username)) {
                    redisTemplate.opsForSet().remove(ONLINE_USERS_SET, username);
                    removedCount++;
                }
            }
            if (removedCount > 0) {
                log.debug("清理过期在线用户: {} 个, 当前在线: {} 人",
                        removedCount, redisTemplate.opsForSet().size(ONLINE_USERS_SET));
            }
        } catch (Exception e) {
            log.error("清理过期在线用户时发生异常", e);
        }
    }

    /**
     * 获取所有在线用户名
     */
    public Set<String> getOnlineUsers() {
        Set<Object> members = redisTemplate.opsForSet().members(ONLINE_USERS_SET);
        if (members == null || members.isEmpty()) {
            return Collections.emptySet();
        }
        return members.stream()
                .map(Object::toString)
                .filter(this::isUserOnline) // 二次过滤，剔除TTL过期但集合未及时清理的
                .collect(Collectors.toSet());
    }

    /**
     * 获取用户当前设备ID
     */
    public String getDeviceId(String username) {
        Object deviceId = redisTemplate.opsForValue().get(USER_ONLINE_PREFIX + username);
        return deviceId != null ? deviceId.toString() : null;
    }

    /**
     * 检查当前连接是否是被顶号的旧设备
     * 仅当 kick 标记记录的设备ID与当前连接的设备ID一致时才判定为被顶号并清除标记。
     * 新登录设备（顶号方）建立连接时不会被误判为被顶号。
     * @param username 用户名
     * @param deviceId 当前连接的设备ID
     * @return true=当前连接是被顶号的旧设备（标记已清除），false=非被顶号设备或设备ID不匹配
     */
    public boolean isKickedDevice(String username, String deviceId) {
        if (deviceId == null || deviceId.isEmpty()) {
            return false;
        }
        String kickKey = USER_KICK_PREFIX + username;
        Object kickedDeviceId = redisTemplate.opsForValue().get(kickKey);
        if (kickedDeviceId != null && deviceId.equals(kickedDeviceId.toString())) {
            // 清除kick标记，避免重复检测
            redisTemplate.delete(kickKey);
            return true;
        }
        return false;
    }

    /**
     * 批量检查用户在线状态（用于联系人列表）
     * @param usernames 用户名列表
     * @return Map<username, isOnline>
     */
    public Map<String, Boolean> batchCheckOnline(Collection<String> usernames) {
        Map<String, Boolean> result = new HashMap<>();
        if (usernames == null || usernames.isEmpty()) {
            return result;
        }
        for (String username : usernames) {
            result.put(username, isUserOnline(username));
        }
        return result;
    }
}