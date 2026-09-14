package com.im.pivot.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 心跳服务
 * 1. 用户登录时，在Redis中写入 key=`user:online:{username}`，value=deviceId，TTL=150秒
 * 2. 前端每隔30秒发送心跳请求，此服务刷新TTL
 * 3. 如果用户断网/关闭页面，心跳停止，TTL过期后Redis自动清理key
 * 4. 无需任何数据库轮询或定时任务！
 */
@Service
@RequiredArgsConstructor
public class HeartbeatService {
    private final OnlineUserService onlineUserService;

    /**
     * 处理心跳：刷新Redis中用户在线状态的TTL
     * 不再写入数据库，IO开销极小
     */
    public void processHeartbeat(String username) {
        onlineUserService.refreshHeartbeat(username);
    }
}