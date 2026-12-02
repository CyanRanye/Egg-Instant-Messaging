package com.im.pivot.service;

import java.util.Collection;
import java.util.Map;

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
public interface OnlineUserService {
    /** 心跳续期结果：OK=正常；DEVICE_MISMATCH=当前连接属于被顶掉的旧设备，调用方应立即踢掉 */
    enum HeartbeatResult {
        OK,
        DEVICE_MISMATCH,
        UNKNOWN
    }

    /**
     * 用户登录：写入设备信息，并在设备发生变更时把旧设备踢下线。
     *
     * <p>登录成功即视为「该账号由这台设备接管」，因此 online 键在这里写入，
     * 不依赖 WebSocket 连接计数去补写（否则登录到建连之间会出现
     * 「已登录但显示离线」的窗口）。</p>
     *
     * <p>若该账号正处于扫码交接中（存在槽位预留锁），普通登录会被拒绝，
     * 避免旧设备在交接窗口内自动登录把槽位抢回去。</p>
     *
     * @return true 表示该账号此前已在线（发生了顶号）
     */
    boolean userOnline(String username, String deviceId);

    /**
     * 扫码交接完成后写入新设备：跳过槽位预留锁并清除它。
     *
     * <p>只有「服务端已确认旧设备下线、正在为该票据签发 token」这一条路径可以调用，
     * 因为此处的写入天然发生在预留锁的持有者自己身上。</p>
     *
     * @return true 表示签发前一刻仍有设备在线（异常兜底，调用方应记录告警）
     */
    boolean userOnlineAfterHandover(String username, String deviceId);

    /**
     * 建立一条连接：按设备计数 +1，并确保账号处于在线状态。
     *
     * <p>由 WebSocket 端点统一调用（见 {@code WebSocketConfig} 的连接装饰器），
     * 覆盖私聊 / 群聊 / 世界 / 直播等全部端点。</p>
     *
     * @param deviceId 握手 URL 上的 {@code did} 参数；为空表示该连接无法归属设备
     */
    void markOnline(String username, String deviceId);

    /**
     * 关闭一条连接：按设备计数 -1，该设备归零则判定它离线。
     *
     * <p>只有「该设备就是当前权威设备」时才删除 online 键 ——
     * 被顶掉的旧设备连接全部断开，绝不能影响新设备的在线状态。</p>
     */
    void markOffline(String username, String deviceId);

    /**
     * 续期（WS 心跳时调用）：延长 TTL，并校验这条连接是否仍属于当前权威设备。
     *
     * <p>只做 expire 而不校验设备时，被顶掉的设备只要还有一条漏网连接，
     * 就会持续给「新设备」的 online 键续期，形成幽灵在线。这里返回
     * {@link HeartbeatResult#DEVICE_MISMATCH}，由调用方下发 kick 帧并关连接，
     * 让设备校验从「建连那一刻」扩展到「每次心跳」，漏踢可以自愈。</p>
     */
    HeartbeatResult refreshHeartbeat(String username, String deviceId);

    /** HTTP 心跳接口入口（无设备标识） */
    void refreshHeartbeat(String username);

    /** 用户主动登出：清空在线标记与当前设备的连接计数 */
    void userOffline(String username);

    /**
     * 是否在线。
     *
     * <p>判定依据是 {@code user:online:{username}}：登录时写入，
     * 权威设备最后一条 WebSocket 连接关闭时被顶号 / 登出时删除。</p>
     */
    boolean isUserOnline(String username);

    /** 获取用户当前设备 ID */
    String getDeviceId(String username);

    /**
     * 批量检查在线状态（联系人列表 / 管理后台）。
     *
     * <p>内部一次 {@code MGET} 取回整批在线键，调用次数与用户数量无关；
     * 空白用户名按离线处理。</p>
     */
    Map<String, Boolean> batchCheckOnline(Collection<String> usernames);
}
