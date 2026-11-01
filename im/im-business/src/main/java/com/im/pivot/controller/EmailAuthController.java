package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.R;
import com.im.pivot.service.EmailAuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 邮箱认证控制器
 */
@RestController
@RequestMapping("/api/auth/email")
@RequiredArgsConstructor
public class EmailAuthController {
    private final EmailAuthService emailAuthService;

    /**
     * 发送邮箱验证码
     */
    @PostMapping("/send-code")
    @EncryptedApi
    public R<Map<String, Object>> sendVerifyCode(@RequestBody Map<String, String> request) {
        return R.ok(emailAuthService.sendVerifyCode(request));
    }

    /**
     * 验证邮箱验证码并登录
     */
    @PostMapping("/login")
    @EncryptedApi
    public R<Map<String, Object>> loginWithCode(@RequestBody Map<String, String> request,
                                                HttpServletRequest httpRequest,
                                                HttpServletResponse servletResponse) {
        return R.ok(emailAuthService.loginWithCode(request, httpRequest, servletResponse));
    }
}
