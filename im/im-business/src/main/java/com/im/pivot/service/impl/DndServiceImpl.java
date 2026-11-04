package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * 勿扰模式状态。
 *
 * <p>勿扰开关由客户端持有（localStorage），但必须同步到服务端：开启勿扰后客户端会断开
 * 常驻的消息弹窗与语音信令连接，此时被叫在语音在线表里会表现为「离线」。
 * 若服务端不知道勿扰状态，主叫只会看到「对方不在线」，无法区分是没登录、还是刻意不接。</p>
 *
 * <p>按账号存储（跨设备一致）：任一设备开启勿扰，其它设备拨入同样按勿扰处理。
 * 读取失败一律 fail-open —— 状态查询失败不能把正常通话挡在门外。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DndServiceImpl implements DndService {

    private static final String KEY_PREFIX = "user:dnd:";
    /** 与登录态同量级即可；客户端每次切换都会重写，过期只是兜底 */
    private static final Duration TTL = Duration.ofDays(30);

    private final RedisTemplate<String, Object> redisTemplate;

    /** 设置或取消勿扰状态。 */
    @Override
    public void set(String username, boolean enabled) {
        if (username == null || username.isBlank()) {
            return;
        }
        String key = KEY_PREFIX + username;
        try {
            if (enabled) {
                redisTemplate.opsForValue().set(key, "1", TTL);
            } else {
                redisTemplate.delete(key);
            }
        } catch (Exception e) {
            log.warn("更新勿扰状态失败: user={}, enabled={}, error={}", username, enabled, e.getMessage());
        }
    }

    /** 读取勿扰状态，异常时按未开启处理。 */
    @Override
    public boolean isDnd(String username) {
        if (username == null || username.isBlank()) {
            return false;
        }
        try {
            return "1".equals(redisTemplate.opsForValue().get(KEY_PREFIX + username));
        } catch (Exception e) {
            log.warn("读取勿扰状态失败: user={}, error={}", username, e.getMessage());
            return false;
        }
    }
}
