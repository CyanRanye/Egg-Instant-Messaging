package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.service.AuthRefreshService;
import com.im.pivot.util.TokenCookieUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 认证刷新控制器
 * 安全架构：refreshToken 存 HttpOnly Cookie（浏览器请求自动携带），
 * 本接口从 Cookie 读取 refreshToken，换取新的一对 Token，并重新下发 HttpOnly Cookie。
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthRefreshController {
    private final AuthRefreshService authRefreshService;

    /**
     * 使用 Cookie 中的 refreshToken 换取新的 Token 对
     */
    @PostMapping("/refreshToken")
    public R<Map<String, Object>> refreshToken(
            @CookieValue(value = TokenCookieUtil.REFRESH_TOKEN_COOKIE, required = false) String refreshToken,
            HttpServletRequest request,
            HttpServletResponse response) {
        return R.ok(authRefreshService.refreshToken(refreshToken, request, response));
    }

    /**
     * 登出：清除 refreshToken HttpOnly Cookie（无鉴权，网关白名单直通）
     */
    @PostMapping("/logout")
    public R<Void> logout(
            @CookieValue(value = TokenCookieUtil.REFRESH_TOKEN_COOKIE, required = false) String refreshToken,
            HttpServletRequest request,
            HttpServletResponse response) {
        authRefreshService.logout(refreshToken, request, response);
        return R.ok();
    }
}
