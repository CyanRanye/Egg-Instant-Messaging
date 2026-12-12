package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.service.CaptchaService;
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
    private final CaptchaService captchaService;

    /**
     * 发送邮箱验证码
     */
    @PostMapping("/send-code")
    public R<Map<String, Object>> sendVerifyCode(@RequestBody Map<String, String> request) {
        return R.ok(emailAuthService.sendVerifyCode(request));
    }

    /**
     * 验证邮箱验证码并登录
     */
    @PostMapping("/login")
    public R<Map<String, Object>> loginWithCode(@RequestBody Map<String, String> request,
                                                HttpServletRequest httpRequest,
                                                HttpServletResponse servletResponse) {
        // 邮箱验证码用 code 字段，图形验证码单独用 captchaCode，避免与邮件验证码混淆
        captchaService.validate(request.get("captchaId"), request.get("captchaCode"));
        return R.ok(emailAuthService.loginWithCode(request, httpRequest, servletResponse));
    }
}
