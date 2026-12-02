package com.im.pivot.service;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.Map;

/**
 * 扫码登录（设备交接）服务。
 *
 * <p><b>与顶号的区别</b>：顶号是「新设备登录 → 服务端踢旧设备」，用户是被动的；
 * 扫码登录是「用户在旧设备上主动授权 → 旧设备自己退出 → 服务端确认槽位已空 → 才签发新 token」。
 * 因为新 token 是在 {@code user:online} 已清空之后才写入的，
 * {@code OnlineUserServiceImpl#userOnline} 里 {@code alreadyOnline=false}，
 * 不会走顶号分支 —— 对服务端而言这是一次<b>普通首登</b>，不是踢人。</p>
 *
 * <p><b>状态机</b>：
 * <pre>
 * CREATED  → SCANNED → AUTHORIZED → SWITCHING → READY/ISSUED → CONSUMED
 *                ↘ CANCELLED        ↘ EXPIRED
 * </pre>
 * 关键在于 AUTHORIZED 只代表「用户同意交接」，此时旧设备仍在线、PC 仍无 token；
 * 只有旧设备真正下线（{@code user:online} 清空）后才进入 ISSUED。</p>
 */
public interface QrLoginService {

    /** 票据状态（同时用于接口返回，前端按它决定文案与动效）。 */
    String ST_CREATED = "CREATED";
    String ST_SCANNED = "SCANNED";
    String ST_AUTHORIZED = "AUTHORIZED";
    String ST_SWITCHING = "SWITCHING";
    String ST_ISSUED = "ISSUED";
    String ST_CANCELLED = "CANCELLED";
    String ST_EXPIRED = "EXPIRED";
    String ST_REJECTED = "REJECTED";

    /**
     * PC 侧创建票据。免鉴权，凭 IP 限频。
     *
     * @return ticketId / pollSecret / deviceId / qrPayload / expireAt
     */
    Map<String, Object> create(String clientIp, String userAgent);

    /**
     * PC 侧轮询。同一接口承担「查询状态」与「兑换 token」两个职责 ——
     * 槽位一旦为空，在本次响应里直接签发，避免多一次 RTT 扩大「两端都不可用」的窗口。
     */
    Map<String, Object> poll(String ticketId, String pollSecret,
                             HttpServletRequest request, HttpServletResponse response);

    /**
     * APP 扫码：把当前登录账号绑定到票据（此步不下线任何设备）。
     */
    Map<String, Object> scan(String ticketId, String username, String deviceId, String clientIp);

    /**
     * APP 确认授权：返回 ready 后由 App 自行调用登出接口主动下线。
     *
     * <p>此步仍<b>不签发</b>任何 token，也<b>不</b>清理旧设备，
     * 只写一把「槽位预留锁」防止旧设备在交接过程中被自动登录抢回。</p>
     */
    Map<String, Object> authorize(String ticketId, String username, String deviceId);

    /** 取消（PC 关闭弹窗或 APP 反悔）。 */
    void cancel(String ticketId, String pollSecret);
}
