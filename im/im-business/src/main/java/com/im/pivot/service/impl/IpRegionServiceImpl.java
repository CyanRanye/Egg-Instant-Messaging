package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.pivot.util.IpRegionUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import java.time.Duration;

/**
 * IP 属地服务
 * - 消息实时场景：按 IP 直接查离线库（{@link IpRegionUtil}），零网络开销
 * - 用户资料/管理后台场景：登录或注册时将用户 IP 属地写入 Redis
 *   （key: user:ipregion:username），资料接口与后台列表从 Redis 读取，
 *   无需修改数据库表结构
 */
@Service
@RequiredArgsConstructor
public class IpRegionServiceImpl implements IpRegionService {
    private static final String KEY_PREFIX = "user:ipregion:";
    private static final Duration REGION_TTL = Duration.ofDays(30);
    private final IpRegionUtil ipRegionUtil;
    private final RedisTemplate<String, Object> redisTemplate;

    /** 按 IP 实时查询属地（消息场景）。 */
    @Override
    public String getByIp(String ip) {
        return ipRegionUtil.getRegion(ip);
    }

    /** 记录用户当前 IP 属地（登录/注册时调用）。 */
    @Override
    public void recordUserRegion(String username, String ip) {
        if (username == null || username.isBlank() || ip == null || ip.isBlank()) {
            return;
        }
        String region = ipRegionUtil.getRegion(ip);
        if (region == null) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(KEY_PREFIX + username, region, REGION_TTL);
        } catch (Exception e) {
            /**
             * Redis 异常不影响主流程
             */
        }
    }

    /** 按用户名读取属地（资料页/历史消息/管理后台）。 */
    @Override
    public String getByUsername(String username) {
        if (username == null || username.isBlank()) {
            return null;
        }
        try {
            Object value = redisTemplate.opsForValue().get(KEY_PREFIX + username);
            return value == null ? null : value.toString();
        } catch (Exception e) {
            return null;
        }
    }
}
