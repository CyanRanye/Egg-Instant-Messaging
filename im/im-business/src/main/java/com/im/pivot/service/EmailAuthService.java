package com.im.pivot.service;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;

/**
 * 邮箱验证码认证服务：下发验证码、校验并登录。
 */
public interface EmailAuthService {
    /**
     * 发送邮箱验证码
     */
    Map<String, Object> sendVerifyCode(Map<String, String> request);

    /**
     * 验证邮箱验证码并登录
     */
    Map<String, Object> loginWithCode(Map<String, String> request,
                                             HttpServletRequest httpRequest,
                                             HttpServletResponse servletResponse);
}
