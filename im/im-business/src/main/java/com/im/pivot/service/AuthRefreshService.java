package com.im.pivot.service;

import com.im.common.jwt.JwtVerifier;
import com.im.common.result.R;
import com.im.pivot.client.AuthClient;
import com.im.pivot.handler.GlobalExceptionHandler.UnauthorizedException;
import com.im.pivot.util.TokenCookieUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/**
 * 认证续期 / 登出服务（浏览器侧）。
 *
 * <p>安全架构：refreshToken 存 HttpOnly Cookie（浏览器请求自动携带），
 * 续期接口从 Cookie 读取 refreshToken，换取新的一对 Token，并重新下发 HttpOnly Cookie。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthRefreshService {
    private final AuthClient authClient;
    private final EimTokenService eimTokenService;
    private final TokenCookieUtil tokenCookieUtil;
    private final JwtVerifier jwtVerifier;

    /**
     * 用 Cookie 中的 refreshToken 换取新的 Token 对。
     */
    public Map<String, Object> refreshToken(String refreshToken,
                                            HttpServletRequest request,
                                            HttpServletResponse response) {
        if (refreshToken == null || refreshToken.isEmpty()) {
            throw new UnauthorizedException("缺少 refreshToken");
        }
        try {
            R<Map<String, String>> refreshResult = authClient.refresh("Bearer " + refreshToken);
            Map<String, String> tokens = refreshResult != null ? refreshResult.getData() : null;
            if (tokens != null && tokens.get("accessToken") != null) {
                String username = tokens.get("username");
                /**
                 * 版本比对：refreshToken 必须是服务端记录的最新一份
                 * （登出/被踢下线后 Redis key 已删除或已被新 token 覆盖，此处拒绝续期）
                 */
                if (username == null || !eimTokenService.isRefreshTokenValid(username, refreshToken)) {
                    throw new UnauthorizedException("refreshToken 已失效，请重新登录");
                }
                /**
                 * 轮换：新 refreshToken 重新写入 HttpOnly Cookie，不下发到响应体
                 */
                tokenCookieUtil.setRefreshTokenCookie(response, request, tokens.get("refreshToken"));
                /**
                 * 同步更新 Redis 中的最新 token 记录
                 */
                eimTokenService.storeTokens(username, tokens.get("accessToken"), tokens.get("refreshToken"));
                Map<String, Object> responseBody = new HashMap<>();
                responseBody.put("accessToken", tokens.get("accessToken"));
                return responseBody;
            }
        } catch (UnauthorizedException e) {
            throw e;
        } catch (Exception e) {
            /**
             * Feign 调用失败，可能是 im-auth 未连接或 refreshToken 无效
             */
            log.warn("[认证续期] 调用 im-auth 刷新失败: {}", e.toString());
        }
        throw new UnauthorizedException("刷新令牌无效，请重新登录");
    }

    /**
     * 登出：清除 refreshToken HttpOnly Cookie（无鉴权，网关白名单直通）。
     *
     * <p><b>守卫</b>：只有当请求携带的 refreshToken 仍是账号记录的「最新一份」时
     * 才执行 {@code invalidate}。被顶号的旧设备、登录已轮换到新记录的其他标签页，
     * 它们的 refreshToken 与记录不匹配 —— 若不设守卫，这些设备登出会按账号维度
     * 删除记录，把「新设备的有效会话」一并杀掉。</p>
     */
    public void logout(String refreshToken,
                       HttpServletRequest request,
                       HttpServletResponse response) {
        if (refreshToken != null && !refreshToken.isEmpty()) {
            /**
             * 本地验签解析用户名（refreshToken 与 accessToken 同一密钥签发）
             */
            String username = jwtVerifier.verify(refreshToken);
            if (username != null && !username.isEmpty()
                    && eimTokenService.isRefreshTokenValid(username, refreshToken)) {
                eimTokenService.invalidate(username);
            }
        }
        tokenCookieUtil.clearRefreshTokenCookie(response, request);
    }
}
