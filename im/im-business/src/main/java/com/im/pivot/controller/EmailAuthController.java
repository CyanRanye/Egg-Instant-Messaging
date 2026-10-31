package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.pivot.service.EmailVerifyService;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.util.IpUtils;
import com.im.pivot.util.TokenCookieUtil;
import com.im.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.HashMap;
import java.util.Map;

/**
 * 邮箱认证控制器
 */
@RestController
@RequestMapping("/api/auth/email")
@RequiredArgsConstructor
public class EmailAuthController {
    private final EmailVerifyService emailVerifyService;
    private final IpRegionService ipRegionService;
    private final TokenCookieUtil tokenCookieUtil;

    /**
     * 发送邮箱验证码
     */
    @PostMapping("/send-code")
    @EncryptedApi
    public R<Map<String, Object>> sendVerifyCode(@RequestBody Map<String, String> request) {
        String username = request.get("username");
        if (username == null || username.trim().isEmpty()) {
            return R.badRequest("账户号不能为空");
        }
        Map<String, Object> response = new HashMap<>();
        try {
            String message = emailVerifyService.sendVerifyCode(username.trim());
            response.put("message", message);
            return R.ok(response);
        } catch (RuntimeException e) {
            return R.badRequest(e.getMessage());
        }
    }

    /**
     * 验证邮箱验证码并登录
     */
    @PostMapping("/login")
    @EncryptedApi
    public R<Map<String, Object>> loginWithCode(@RequestBody Map<String, String> request, HttpServletRequest httpRequest,
                                                             HttpServletResponse servletResponse) {
        String username = request.get("username");
        String code = request.get("code");

        if (username == null || username.trim().isEmpty()) {
            return R.badRequest("账户号不能为空");
        }
        if (code == null || code.trim().isEmpty()) {
            return R.badRequest("验证码不能为空");
        }

        try {
            Map<String, String> tokens = emailVerifyService.verifyCodeAndLogin(username.trim(), code.trim());
            // 记录登录时的 IP 属地
            ipRegionService.recordUserRegion(tokens.get("username"), IpUtils.getClientIp(httpRequest));
            // refreshToken 不下发到响应体，改存 HttpOnly Cookie（XSS 不可读）
            tokenCookieUtil.setRefreshTokenCookie(servletResponse, httpRequest, tokens.get("refreshToken"));
            Map<String, Object> response = new HashMap<>();
            response.put("message", "登录成功");
            response.put("accessToken", tokens.get("accessToken"));
            response.put("deviceId", tokens.get("deviceId"));
            response.put("username", tokens.get("username"));
            return R.ok(response);
        } catch (RuntimeException e) {
            return R.badRequest(e.getMessage());
        }
    }
}