package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.util.IpUtils;
import com.im.pivot.util.TokenCookieUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/**
 * 邮箱验证码认证服务：下发验证码、校验并登录。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailAuthServiceImpl implements EmailAuthService {
    private final EmailVerifyService emailVerifyService;
    private final IpRegionService ipRegionService;
    private final TokenCookieUtil tokenCookieUtil;

    /** 发送邮箱验证码。 */
    @Override
    public Map<String, Object> sendVerifyCode(Map<String, String> request) {
        String username = request == null ? null : request.get("username");
        if (username == null || username.trim().isEmpty()) {
            throw new BusinessException("账户号不能为空");
        }
        try {
            String message = emailVerifyService.sendVerifyCode(username.trim());
            Map<String, Object> response = new HashMap<>();
            response.put("message", message);
            return response;
        } catch (RuntimeException e) {
            throw new BusinessException(e.getMessage());
        }
    }

    /** 验证邮箱验证码并登录。 */
    @Override
    public Map<String, Object> loginWithCode(Map<String, String> request,
                                             HttpServletRequest httpRequest,
                                             HttpServletResponse servletResponse) {
        String username = request == null ? null : request.get("username");
        String code = request == null ? null : request.get("code");

        if (username == null || username.trim().isEmpty()) {
            throw new BusinessException("账户号不能为空");
        }
        if (code == null || code.trim().isEmpty()) {
            throw new BusinessException("验证码不能为空");
        }

        try {
            Map<String, String> tokens = emailVerifyService.verifyCodeAndLogin(username.trim(), code.trim());
            /**
             * 记录登录时的 IP 属地
             */
            ipRegionService.recordUserRegion(tokens.get("username"), IpUtils.getClientIp(httpRequest));
            /**
             * refreshToken 不下发到响应体，改存 HttpOnly Cookie（XSS 不可读）
             */
            tokenCookieUtil.setRefreshTokenCookie(servletResponse, httpRequest, tokens.get("refreshToken"));

            Map<String, Object> response = new HashMap<>();
            response.put("message", "登录成功");
            response.put("accessToken", tokens.get("accessToken"));
            response.put("deviceId", tokens.get("deviceId"));
            response.put("username", tokens.get("username"));
            return response;
        } catch (RuntimeException e) {
            throw new BusinessException(e.getMessage());
        }
    }
}
