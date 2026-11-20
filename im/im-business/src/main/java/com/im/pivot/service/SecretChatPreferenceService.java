package com.im.pivot.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Map;

/**
 * 密聊接收偏好。
 *
 * <p>默认值是 {@link #MODE_NONE}（不接收任何密聊）——用户不主动开启就完全不参与密聊，
 * 前端据此决定登录时不接入密聊 WSS，服务端据此在发起阶段直接拒绝。
 * 偏好按账号存 Redis（跨设备一致），读写失败一律 fail-closed（按 none 处理），
 * 避免 Redis 抖动时把密聊消息投递给显式关闭了功能的用户。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SecretChatPreferenceService {

    public static final String MODE_NONE = "none";
    public static final String MODE_FRIENDS = "friends";
    public static final String MODE_ALL = "all";

    public static final String POPUP_ON = "popup";
    public static final String POPUP_SILENT = "silent";

    private static final String KEY_PREFIX = "im:secret:pref:";
    private static final Duration TTL = Duration.ofDays(30);

    private final RedisTemplate<String, Object> redisTemplate;

    /** 读取偏好；Redis 异常或字段缺失时返回全默认值。 */
    public Pref get(String username) {
        Pref defaults = new Pref(MODE_NONE, POPUP_ON);
        if (username == null || username.isBlank()) {
            return defaults;
        }
        try {
            Object raw = redisTemplate.opsForValue().get(KEY_PREFIX + username);
            if (!(raw instanceof Map<?, ?> map)) {
                return defaults;
            }
            String receiveMode = normalizeMode(map.get("receiveMode"));
            String popupMode = normalizePopup(map.get("popupMode"));
            return new Pref(receiveMode, popupMode);
        } catch (Exception e) {
            log.warn("读取密聊偏好失败, username={}, error={}", username, e.getMessage());
            return defaults;
        }
    }

    /** 只判断接收模式是否为「不接收任何密聊」。 */
    public boolean isNone(String username) {
        return MODE_NONE.equals(get(username).receiveMode());
    }

    /** 写入偏好（两个字段都必须给出，避免部分更新语义）。 */
    public void save(String username, String receiveMode, String popupMode) {
        if (username == null || username.isBlank()) {
            return;
        }
        String mode = normalizeMode(receiveMode);
        String popup = normalizePopup(popupMode);
        try {
            // 必须用可反序列化的可变 Map：Redis 值序列化器是 JSON，
            // Map.of() 生成的 ImmutableCollections 没有默认构造函数，读回时会抛异常而回落到默认值。
            Map<String, Object> value = new java.util.LinkedHashMap<>();
            value.put("receiveMode", mode);
            value.put("popupMode", popup);
            redisTemplate.opsForValue().set(KEY_PREFIX + username, value, TTL);
        } catch (Exception e) {
            log.warn("写入密聊偏好失败, username={}, error={}", username, e.getMessage());
        }
    }

    /** 用户改成「不接收」时立即删除 key，语义最干净（读取自然回落到 none）。 */
    public void clear(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        try {
            redisTemplate.delete(KEY_PREFIX + username);
        } catch (Exception e) {
            log.warn("清除密聊偏好失败, username={}, error={}", username, e.getMessage());
        }
    }

    private static String normalizeMode(Object value) {
        if (!(value instanceof String s)) {
            return MODE_NONE;
        }
        return switch (s) {
            case MODE_FRIENDS, MODE_ALL -> s;
            default -> MODE_NONE;
        };
    }

    private static String normalizePopup(Object value) {
        if (!(value instanceof String s)) {
            return POPUP_ON;
        }
        return POPUP_SILENT.equals(s) ? POPUP_SILENT : POPUP_ON;
    }

    /** 接收偏好快照。 */
    public record Pref(String receiveMode, String popupMode) {
        public boolean isNone() {
            return MODE_NONE.equals(receiveMode);
        }

        public boolean isFriendsOnly() {
            return MODE_FRIENDS.equals(receiveMode);
        }

        public boolean isSilent() {
            return POPUP_SILENT.equals(popupMode);
        }
    }
}
