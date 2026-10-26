package com.im.auth.controller;

import com.im.auth.service.AuthService;
import com.im.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;

/**
 * 认证控制器
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService authService;

    /**
     * 登出：清除 refreshToken HttpOnly Cookie（无鉴权，供前端登出时兜底调用）
     */
    @PostMapping("/logout")
    public R<Void> logout(HttpServletResponse response) {
        response.addHeader("Set-Cookie",
                "refreshToken=; Path=/; HttpOnly; Secure; SameSite=Lax; Max-Age=0");
        return R.ok();
    }

    /**
     * 登录
     */
    @PostMapping("/login")
    public R<Map<String, String>> login(
            @RequestBody Map<String, String> request) {
        String username = request.get("username");
        if (username == null || username.trim().isEmpty()) {
            return R.badRequest("用户名不能为空");
        }
        return R.ok(authService.generateTokens(username));
    }

    /**
     * 刷新JWT令牌
     */
    @PostMapping("/refreshToken")
    public R<Map<String, String>> refresh(
            @RequestHeader("Authorization") String refreshToken) {
        Map<String, String> tokens = authService.refreshToken(
                refreshToken.replace("Bearer ", ""));
        if (tokens != null) {
            return R.ok(tokens);
        }
        return R.unauthorized("刷新令牌无效或已过期");
    }
}