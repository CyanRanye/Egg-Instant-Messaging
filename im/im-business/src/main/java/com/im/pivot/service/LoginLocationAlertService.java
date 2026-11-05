package com.im.pivot.service;

import java.util.Map;

/**
 * 登录异地检测服务：登录成功后由前端触发，比较本次与上次登录城市并发送安全提醒。
 */
public interface LoginLocationAlertService {

    /**
     * 检测登录属地是否跨市变化，必要时发送警告邮件。
     *
     * @param username  登录账户号（来自网关验签后的 X-Username）
     * @param ip        客户端真实 IP
     * @param userAgent 浏览器/客户端标识，仅用于邮件描述
     * @return 检测结果（changed / currentLocation / previousLocation / warned）
     */
    Map<String, Object> checkAfterLogin(String username, String ip, String userAgent);

    /**
     * 清除该用户的登录属地快照，关闭异地登录提醒时调用。
     *
     * @param username 登录账户号
     */
    void clearSnapshot(String username);
}
