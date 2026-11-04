package com.im.pivot.service.impl;

import com.im.pivot.service.*;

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
public class HeartbeatServiceImpl implements HeartbeatService {
    private final OnlineUserService onlineUserService;

    /** 处理心跳：刷新 Redis 中用户在线状态的 TTL。 */
    @Override
    public void processHeartbeat(String username) {
        onlineUserService.refreshHeartbeat(username);
    }
}