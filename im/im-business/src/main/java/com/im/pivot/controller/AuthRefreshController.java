package com.im.pivot.controller;

import com.im.common.jwt.JwtVerifier;
import com.im.pivot.client.AuthClient;
import com.im.pivot.service.EimTokenService;
import com.im.pivot.util.TokenCookieUtil;
import com.im.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.HashMap;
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
    private final AuthClient authClient;
    private final EimTokenService eimTokenService;
    private final TokenCookieUtil tokenCookieUtil;
    private final JwtVerifier jwtVerifier;

    @PostMapping("/refreshToken")
    public R<Map<String, Object>> refreshToken(
            @CookieValue(value = TokenCookieUtil.REFRESH_TOKEN_COOKIE, required = false) String refreshToken,
            HttpServletRequest request,
            HttpServletResponse response) {
        if (refreshToken == null || refreshToken.isEmpty()) {
            return R.unauthorized("缺少 refreshToken");
        }
        try {
            R<Map<String, String>> refreshResult = authClient.refresh("Bearer " + refreshToken);
            Map<String, String> tokens = refreshResult != null ? refreshResult.getData() : null;
            if (tokens != null && tokens.get("accessToken") != null) {
                String username = tokens.get("username");
                // 版本比对：refreshToken 必须是服务端记录的最新一份
                // （登出/被踢下线后 Redis key 已删除或已被新 token 覆盖，此处拒绝续期）
                if (username == null || !eimTokenService.isRefreshTokenValid(username, refreshToken)) {
                    return R.unauthorized("refreshToken 已失效，请重新登录");
                }
                // 轮换：新 refreshToken 重新写入 HttpOnly Cookie，不下发到响应体
                tokenCookieUtil.setRefreshTokenCookie(response, request, tokens.get("refreshToken"));
                // 同步更新 Redis 中的最新 token 记录
                eimTokenService.storeTokens(username, tokens.get("accessToken"), tokens.get("refreshToken"));
                Map<String, Object> responseBody = new HashMap<>();
                responseBody.put("accessToken", tokens.get("accessToken"));
                return R.ok(responseBody);
            }
        } catch (Exception e) {
            // Feign 调用失败，可能是 im-auth 未连接或 refreshToken 无效
        }
        return R.unauthorized("刷新令牌无效，请重新登录");
    }

    /**
     * 登出：清除 refreshToken HttpOnly Cookie（无鉴权，网关白名单直通）
     * 若 Cookie 中存在 refreshToken，则解析出用户名并删除其 Redis token 记录，
     * 使已签发的 token 立即失效（管理员控制台登出等只调此接口的场景也能吊销）。
     *
     * <p><b>守卫</b>：只有当请求携带的 refreshToken 仍是账号记录的「最新一份」时
     * 才执行 {@code invalidate}。被顶号的旧设备、登录已轮换到新记录的其他标签页，
     * 它们的 refreshToken 与记录不匹配 —— 若不设守卫，这些设备登出会按账号维度
     * 删除记录，把「新设备的有效会话」一并杀掉，直接后果是新设备的 WebSocket
     * 全部被握手校验拒绝（无限「会话已失效」），直到它自己重新登录。</p>
     */
    @PostMapping("/logout")
    public R<Void> logout(
            @CookieValue(value = TokenCookieUtil.REFRESH_TOKEN_COOKIE, required = false) String refreshToken,
            HttpServletRequest request,
            HttpServletResponse response) {
        if (refreshToken != null && !refreshToken.isEmpty()) {
            // 本地验签解析用户名（refreshToken 与 accessToken 同一密钥签发）
            String username = jwtVerifier.verify(refreshToken);
            if (username != null && !username.isEmpty()
                    && eimTokenService.isRefreshTokenValid(username, refreshToken)) {
                eimTokenService.invalidate(username);
            }
        }
        tokenCookieUtil.clearRefreshTokenCookie(response, request);
        return R.ok();
    }
}
