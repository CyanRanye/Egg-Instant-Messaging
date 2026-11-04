package com.im.pivot.service;

import java.util.Map;

/**
 * 邮箱验证码服务类
 */
public interface EmailVerifyService {
    /**
     * 下发邮箱验证码
     */
    String sendVerifyCode(String username);

    /**
     * 校验邮箱验证码并完成登录，返回 Token 与设备信息
     */
    Map<String, String> verifyCodeAndLogin(String username, String code);
}
