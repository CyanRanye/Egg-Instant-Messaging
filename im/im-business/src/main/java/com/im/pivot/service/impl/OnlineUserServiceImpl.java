package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 在线用户服务
 *
 * <p><b>在线模型</b>：Redis 里维护两类键 ——
 * <ul>
 *   <li>{@code user:online:{username}}：当前<b>权威设备 ID</b>。登录时写入，
 *       登出 / 权威设备最后一条连接断开 / 被顶号时删除。它同时是
 *       「好友看到的在线状态」和「顶号判定」的唯一依据。</li>
 *   <li>{@code user:conn:{username}:{deviceId}}：<b>按设备</b>的连接计数。
 *       同设备多页签时只有该设备的最后一条连接消失才算它离线。</li>
 * </ul>
 *
 * <p><b>为什么必须按设备而不是全局计数</b>：若只用全局计数 {@code user:conn:{username}}，
 * 归零就删 {@code user:online:{username}}；而顶号时「被顶掉的设备的连接」是在
 * 「新设备写入 online」之后才关闭的，这次清理会误删新设备的在线标记，
 * 导致：① 后续登录判定为「未在线」从而不触发顶号；② 好友列表里该账号显示离线。
 * 按设备计数后，非权威设备的连接关闭永远不会动到 online 键。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OnlineUserServiceImpl implements OnlineUserService {

    private static final String USER_ONLINE_PREFIX = "user:online:";
    private static final String USER_CONN_PREFIX = "user:conn:";
    /**
     * 扫码交接的槽位预留锁：value = ticketId。
     *
     * <p>授权之后、PC 兑换之前，该账号的普通登录必须被拒绝，
     * 否则退出登录的旧设备一旦自动登录，就会把槽位抢回去，PC 永远等不到空位。</p>
     */
    private static final String HANDOVER_LOCK_PREFIX = "im:handover:lock:";

    /** 在线标记与连接计数的 TTL。连接存活期间持续续期，TTL 仅用于兜底清理 */
    private static final long ONLINE_TTL_SECONDS = 900;

    private final RedisTemplate<String, Object> redisTemplate;
    private final UserNodeRegistry userNodeRegistry;
    private final UserKickService userKickService;

    /** 用户登录：写入设备信息，并在设备发生变更时把旧设备踢下线。 */
    @Override
    public boolean userOnline(String username, String deviceId) {
        assertNoHandover(username);
        return doUserOnline(username, deviceId);
    }

    /**
     * 扫码交接完成：清除预留锁后写入新设备。
     *
     * <p>此时该账号的 online 键已被旧设备的登出清空，
     * {@link #doUserOnline} 会按「首次登录」处理，不会触发顶号。</p>
     */
    @Override
    public boolean userOnlineAfterHandover(String username, String deviceId) {
        if (username == null || username.isBlank()) {
            return false;
        }
        redisTemplate.delete(HANDOVER_LOCK_PREFIX + username);
        return doUserOnline(username, deviceId);
    }

    /**
     * 交接窗口内拒绝普通登录。
     *
     * <p>失败即为「正在切换到电脑端」，前端按此提示用户稍候，
     * 不能放行——放行就等于把刚腾出来的槽位又占了回去。</p>
     */
    private void assertNoHandover(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        Boolean locked = redisTemplate.hasKey(HANDOVER_LOCK_PREFIX + username);
        if (Boolean.TRUE.equals(locked)) {
            throw new com.im.pivot.handler.GlobalExceptionHandler.BusinessException(
                    "正在切换到电脑端，请稍候再试");
        }
    }

    private boolean doUserOnline(String username, String deviceId) {
        String onlineKey = onlineKey(username);
        Object previous = redisTemplate.opsForValue().get(onlineKey);
        String oldDeviceId = previous == null ? null : previous.toString();
        boolean alreadyOnline = oldDeviceId != null;
        boolean deviceChanged = alreadyOnline && deviceId != null && !deviceId.equals(oldDeviceId);

        if (deviceChanged) {
            /**
             * 关键：旧设备的连接计数立即作废。
             * 它的连接随后会被 UserKickService 踢掉并回调 markOffline，
             * 若计数还在，就会把「新设备的 online 标记」误删（顶号第二次失效的根因）。
             */
            redisTemplate.delete(connKey(username, oldDeviceId));
            /**
             * 注意：这里**不要**调用 eimTokenService.invalidate(username)。
             * 该操作按账号维度删除 eim:refresh 记录，而调用方是在这之后才签发并
             * storeTokens 的，中间存在 Feign 调用窗口 —— 窗口内该账号所有 WebSocket
             * （包括新设备自己的）都会因「会话记录不存在」被握手校验拒绝；
             * 若登录在 Feign 之后中断，记录更是永久丢失。
             * 旧设备的令牌吊销由 storeTokens 的「整串比对轮换」语义天然完成：
             * 记录被覆盖后，旧 refreshToken 不匹配，isRefreshTokenValid 直接返回 false。
             */
        }

        redisTemplate.opsForValue().set(onlineKey, deviceId, ONLINE_TTL_SECONDS, TimeUnit.SECONDS);

        if (deviceChanged) {
            /**
             * 事件驱动顶号：本地摘连接 + 跨节点广播
             */
            userKickService.kick(username, deviceId);
        }
        return alreadyOnline;
    }

    /** 建立一条连接：按设备计数 +1，并确保账号处于在线状态。 */
    @Override
    public void markOnline(String username, String deviceId) {
        if (username == null || username.isBlank()) {
            return;
        }
        boolean hasDevice = deviceId != null && !deviceId.isBlank();
        if (!hasDevice) {
            /**
             * 无法归属设备的连接不参与计数，也不影响 online 键
             * （online 由登录写入、登出/顶号删除，缺 did 不会把账号拖成离线）
             */
            log.warn("[在线状态] 连接缺少设备标识，跳过计数: username={}", username);
            return;
        }

        String currentDevice = getDeviceId(username);

        /**
         * 兜底：当前连接属于被顶掉的旧设备 —— 覆盖「登录时踢人推送丢失 + 旧设备重连」的情况
         */
        if (currentDevice != null && !deviceId.equals(currentDevice)) {
            com.im.pivot.monitor.SessionRegistry.get()
                    .kickUser(username, UserKickService.REASON);
            return;
        }

        /**
         * 无基线（典型场景：业务服务重启清理过 user:online，但客户端还握着有效 token 重连）。
         * 此时必须补写 online 键，否则会出现「连得上、能发消息，但好友看到离线」。
         */
        if (currentDevice == null) {
            redisTemplate.opsForValue()
                    .set(onlineKey(username), deviceId, ONLINE_TTL_SECONDS, TimeUnit.SECONDS);
        }

        String connKey = connKey(username, deviceId);
        redisTemplate.opsForValue().increment(connKey);
        redisTemplate.expire(connKey, ONLINE_TTL_SECONDS, TimeUnit.SECONDS);
        /**
         * 无论这是第几条连接都要续期 online：只靠「第一条」写入时，
         * 计数一旦残留就再也写不回去，账号会长期卡在离线态。
         */
        redisTemplate.expire(onlineKey(username), ONLINE_TTL_SECONDS, TimeUnit.SECONDS);

        userNodeRegistry.refresh(username);
    }

    /** 关闭一条连接：按设备计数 -1，该设备归零则判定它离线。 */
    @Override
    public void markOffline(String username, String deviceId) {
        if (username == null || username.isBlank()) {
            return;
        }
        if (deviceId == null || deviceId.isBlank()) {
            return;
        }
        String connKey = connKey(username, deviceId);
        /**
         * 只有确实计过数的连接才递减：连接建立时被拒（未认证 / 被顶号）就关闭的情况下，
         * DECR 会把不存在的 key 建成 -1，并误删同一账号其他设备的在线标记。
         */
        if (!Boolean.TRUE.equals(redisTemplate.hasKey(connKey))) {
            return;
        }
        Long remaining = redisTemplate.opsForValue().decrement(connKey);
        if (remaining == null || remaining <= 0) {
            redisTemplate.delete(connKey);
            /**
             * 关键：仅当断开的是「当前权威设备」的最后一条连接，才算账号离线
             */
            if (deviceId.equals(getDeviceId(username))) {
                redisTemplate.delete(onlineKey(username));
            }
        } else {
            /**
             * 该设备仍有其他连接，续期避免计数在长连接期间过期
             */
            redisTemplate.expire(connKey, ONLINE_TTL_SECONDS, TimeUnit.SECONDS);
        }
    }

    /** 续期（WS 心跳时调用）：延长 TTL，并校验这条连接是否仍属于当前权威设备。 */
    @Override
    public HeartbeatResult refreshHeartbeat(String username, String deviceId) {
        if (username == null || username.isBlank()) {
            return HeartbeatResult.UNKNOWN;
        }
        if (deviceId == null || deviceId.isBlank()) {
            /**
             * 未提供设备标识：退化为无判定行为，只续期
             */
            redisTemplate.expire(onlineKey(username), ONLINE_TTL_SECONDS, TimeUnit.SECONDS);
            userNodeRegistry.refresh(username);
            return HeartbeatResult.UNKNOWN;
        }

        String currentDevice = getDeviceId(username);
        if (currentDevice != null && !currentDevice.equals(deviceId)) {
            return HeartbeatResult.DEVICE_MISMATCH;
        }

        if (currentDevice == null) {
            /**
             * 无基线（如重启后清理过）：重新认领，避免长期卡在离线
             */
            redisTemplate.opsForValue()
                    .set(onlineKey(username), deviceId, ONLINE_TTL_SECONDS, TimeUnit.SECONDS);
        } else {
            redisTemplate.expire(onlineKey(username), ONLINE_TTL_SECONDS, TimeUnit.SECONDS);
        }
        redisTemplate.expire(connKey(username, deviceId), ONLINE_TTL_SECONDS, TimeUnit.SECONDS);
        userNodeRegistry.refresh(username);
        return HeartbeatResult.OK;
    }

    /** HTTP 心跳接口入口（无设备标识）。 */
    @Override
    public void refreshHeartbeat(String username) {
        refreshHeartbeat(username, null);
    }

    /** 用户主动登出：清空在线标记与当前设备的连接计数。 */
    @Override
    public void userOffline(String username) {
        String currentDevice = getDeviceId(username);
        redisTemplate.delete(onlineKey(username));
        if (currentDevice != null && !currentDevice.isBlank()) {
            redisTemplate.delete(connKey(username, currentDevice));
        }
    }

    /** 是否在线。 */
    @Override
    public boolean isUserOnline(String username) {
        if (username == null || username.isBlank()) {
            return false;
        }
        return Boolean.TRUE.equals(redisTemplate.hasKey(onlineKey(username)));
    }

    /** 获取用户当前设备 ID。 */
    @Override
    public String getDeviceId(String username) {
        Object deviceId = redisTemplate.opsForValue().get(onlineKey(username));
        return deviceId != null ? deviceId.toString() : null;
    }

    /** 批量检查在线状态（联系人列表 / 管理后台），一次 MGET，成本与用户数量无关。 */
    @Override
    public Map<String, Boolean> batchCheckOnline(Collection<String> usernames) {
        Map<String, Boolean> result = new HashMap<>();
        if (usernames == null || usernames.isEmpty()) {
            return result;
        }

        Set<String> validNames = new LinkedHashSet<>();
        for (String username : usernames) {
            if (username == null || username.isBlank()) {
                result.put(username, false);
            } else {
                validNames.add(username);
            }
        }
        if (validNames.isEmpty()) {
            return result;
        }

        List<String> keys = new ArrayList<>(validNames.size());
        for (String username : validNames) {
            keys.add(onlineKey(username));
        }
        List<Object> values = redisTemplate.opsForValue().multiGet(keys);
        int index = 0;
        for (String username : validNames) {
            Object value = values != null && index < values.size() ? values.get(index) : null;
            /**
             * 在线键存的是权威设备 ID：有值即在线，null 表示键不存在
             */
            result.put(username, value != null);
            index++;
        }
        return result;
    }

    /**
     * 构造在线状态 Redis 键
     */
    private static String onlineKey(String username) {
        return USER_ONLINE_PREFIX + username;
    }

    /**
     * 按设备的连接计数键。
     *
     * <p>注意前缀 {@code user:conn:} 同时被 {@code RedisCacheCleaner} 用于启动清理，
     * 改动键结构时两边要一起改。</p>
     */
    private static String connKey(String username, String deviceId) {
        return USER_CONN_PREFIX + username + ":" + deviceId;
    }
}
