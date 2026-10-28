package com.im.pivot.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 在线用户服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OnlineUserService {

    private static final String USER_ONLINE_PREFIX = "user:online:";
    private static final String USER_CONN_PREFIX = "user:conn:";

    /** 在线标记与连接计数的 TTL。连接存活期间持续续期，TTL 仅用于兜底清理 */
    private static final long ONLINE_TTL_SECONDS = 900;

    private final RedisTemplate<String, Object> redisTemplate;
    private final EimTokenService eimTokenService;
    private final UserNodeRegistry userNodeRegistry;
    private final UserKickService userKickService;

    /**
     * 用户登录：写入设备信息，并在设备发生变更时把旧设备踢下线。
     *
     * <p>登录成功即可视为「至少有一条连接即将建立」，因此这里同时把连接计数置为 1；
     * 随后 WS 建连会再 INCR 一次，两条路径不会互相覆盖。</p>
     *
     * @return true 表示该账号此前已在线（发生了顶号）
     */
    public boolean userOnline(String username, String deviceId) {
        String onlineKey = USER_ONLINE_PREFIX + username;
        Object previous = redisTemplate.opsForValue().get(onlineKey);
        String oldDeviceId = previous == null ? null : previous.toString();
        boolean alreadyOnline = oldDeviceId != null;
        boolean deviceChanged = alreadyOnline && deviceId != null && !deviceId.equals(oldDeviceId);

        if (deviceChanged) {
            // 旧设备 token 立即失效（无法再续期）；新 token 由调用方在之后签发
            eimTokenService.invalidate(username);
        }

        redisTemplate.opsForValue().set(onlineKey, deviceId, ONLINE_TTL_SECONDS, TimeUnit.SECONDS);

        if (deviceChanged) {
            // 事件驱动顶号：本地摘连接 + 跨节点广播，取代客户端轮询 validateDevice
            userKickService.kick(username, deviceId);
        }
        return alreadyOnline;
    }

    /**
     * 建立一条连接：连接计数 +1，并刷新设备信息。
     *
     * <p>由 WebSocket 端点统一调用（见 {@code WebSocketConfig} 的连接装饰器），
     * 覆盖私聊 / 群聊 / 世界 / 直播等全部端点。</p>
     */
    public void markOnline(String username, String deviceId) {
        if (username == null || username.isBlank()) {
            return;
        }
        // 兜底：若当前连接携带的 deviceId 与账号当前设备不一致，说明这是被顶掉的旧设备。
        // 正常路径由登录时的 UserKickService 推送踢人，这里覆盖「推送丢失 + 旧设备重连」的情况。
        String currentDevice = getDeviceId(username);
        if (currentDevice != null && deviceId != null && !deviceId.isBlank()
                && !deviceId.equals(currentDevice)) {
            com.im.pivot.monitor.SessionRegistry.get()
                    .kickUser(username, UserKickService.REASON);
            return;
        }

        String connKey = USER_CONN_PREFIX + username;
        Long count = redisTemplate.opsForValue().increment(connKey);
        redisTemplate.expire(connKey, ONLINE_TTL_SECONDS, TimeUnit.SECONDS);
        if (count != null && count <= 1) {
            // 首个连接：刷新设备信息与在线标记
            if (deviceId != null && !deviceId.isBlank()) {
                redisTemplate.opsForValue()
                        .set(USER_ONLINE_PREFIX + username, deviceId, ONLINE_TTL_SECONDS, TimeUnit.SECONDS);
            } else {
                redisTemplate.expire(USER_ONLINE_PREFIX + username, ONLINE_TTL_SECONDS, TimeUnit.SECONDS);
            }
        }
        userNodeRegistry.refresh(username);
    }

    /**
     * 关闭一条连接：连接计数 -1，归零则判定离线。
     *
     * <p>用 DECR 而非「直接删 key」，是为了区分「关掉其中一个页签」和「全部断开」——
     * 同账号多端 / 多页签时，只有最后一条连接消失才算离线。</p>
     */
    public void markOffline(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        String connKey = USER_CONN_PREFIX + username;
        // 只有确实计过数的连接才递减：连接建立时被拒（未认证 / 被顶号）就关闭的情况下，
        // DECR 会把不存在的 key 建成 -1，并误删同一账号其他连接的在线标记。
        if (!Boolean.TRUE.equals(redisTemplate.hasKey(connKey))) {
            return;
        }
        Long remaining = redisTemplate.opsForValue().decrement(connKey);
        if (remaining == null || remaining <= 0) {
            redisTemplate.delete(connKey);
            redisTemplate.delete(USER_ONLINE_PREFIX + username);
        } else {
            // 仍有其他连接，续期避免计数在长连接期间过期
            redisTemplate.expire(connKey, ONLINE_TTL_SECONDS, TimeUnit.SECONDS);
        }
    }

    /**
     * 续期（WS 心跳时调用）：只延长 TTL，不再做任何集合写入。
     */
    public void refreshHeartbeat(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        redisTemplate.expire(USER_ONLINE_PREFIX + username, ONLINE_TTL_SECONDS, TimeUnit.SECONDS);
        redisTemplate.expire(USER_CONN_PREFIX + username, ONLINE_TTL_SECONDS, TimeUnit.SECONDS);
        userNodeRegistry.refresh(username);
    }

    /** 用户主动登出：直接清空全部在线标记 */
    public void userOffline(String username) {
        redisTemplate.delete(USER_ONLINE_PREFIX + username);
        redisTemplate.delete(USER_CONN_PREFIX + username);
    }

    /**
     * 是否在线。
     *
     * <p>判定依据是 {@code user:online:{username}}：登录时写入，最后一条 WebSocket 连接关闭
     * （连接计数归零）时删除。因此「登录成功但还没建连」的短暂窗口也会被视为在线，
     * 与单点登录、好友在线状态的历史语义保持一致。</p>
     */
    public boolean isUserOnline(String username) {
        if (username == null || username.isBlank()) {
            return false;
        }
        return Boolean.TRUE.equals(redisTemplate.hasKey(USER_ONLINE_PREFIX + username));
    }

    /** 获取用户当前设备 ID */
    public String getDeviceId(String username) {
        Object deviceId = redisTemplate.opsForValue().get(USER_ONLINE_PREFIX + username);
        return deviceId != null ? deviceId.toString() : null;
    }

    /**
     * 批量检查在线状态（联系人列表），逐个 EXISTS，成本与联系人数量成正比。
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
