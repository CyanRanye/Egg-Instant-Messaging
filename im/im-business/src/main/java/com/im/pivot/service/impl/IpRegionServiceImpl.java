package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.pivot.util.IpRegionUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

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

    /** 按用户名读取属地（资料页/管理后台单用户场景）。 */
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

    /**
     * 按用户名批量读取属地（历史消息/管理后台列表）。
     *
     * <p>一次 {@code MGET} 取回整批，替代「每条消息一次 GET」；
     * 去重 + 过滤空白用户名，避免无意义键；未命中的用户不出现在结果中。</p>
     */
    @Override
    public Map<String, String> batchGetByUsernames(Collection<String> usernames) {
        if (usernames == null || usernames.isEmpty()) {
            return Collections.emptyMap();
        }
        LinkedHashSet<String> validNames = new LinkedHashSet<>();
        for (String username : usernames) {
            if (username != null && !username.isBlank()) {
                validNames.add(username);
            }
        }
        if (validNames.isEmpty()) {
            return Collections.emptyMap();
        }
        List<String> keys = new ArrayList<>(validNames.size());
        for (String username : validNames) {
            keys.add(KEY_PREFIX + username);
        }
        try {
            List<Object> values = redisTemplate.opsForValue().multiGet(keys);
            if (values == null || values.isEmpty()) {
                return Collections.emptyMap();
            }
            Map<String, String> result = new HashMap<>(validNames.size());
            int index = 0;
            for (String username : validNames) {
                Object value = index < values.size() ? values.get(index) : null;
                if (value != null) {
                    result.put(username, value.toString());
                }
                index++;
            }
            return result;
        } catch (Exception e) {
            /**
             * Redis 异常不影响读接口：返回空 Map，属地字段按 null 下发
             */
            return Collections.emptyMap();
        }
    }
}
