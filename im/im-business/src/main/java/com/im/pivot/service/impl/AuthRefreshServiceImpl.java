package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.common.jwt.JwtVerifier;
import com.im.common.result.R;
import com.im.pivot.client.AuthClient;
import com.im.pivot.handler.GlobalExceptionHandler.UnauthorizedException;
import com.im.pivot.monitor.SessionRegistry;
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
public class AuthRefreshServiceImpl implements AuthRefreshService {
    private final AuthClient authClient;
    private final EimTokenService eimTokenService;
    private final TokenCookieUtil tokenCookieUtil;
    private final JwtVerifier jwtVerifier;

    /** 用 Cookie 中的 refreshToken 换取新的 Token 对。 */
    @Override
    public Map<String, Object> refreshToken(String refreshToken,
                                            HttpServletRequest request,
                                            HttpServletResponse response) {
        if (refreshToken == null || refreshToken.isEmpty()) {
            // quiet：匿名访客没有 Cookie 是常态，不是异常。
            // 正常流量下这类请求已在网关被就地 401（RefreshTokenGateFilter），
            // 这里只兜直连/内部调用，日志降到 debug 避免被刷。
            throw new UnauthorizedException("缺少 refreshToken", true);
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

    /** 清除刷新令牌 Cookie 并登出。 */
    @Override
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
            /**
             * 登出接口必须关闭该账号已建立的 WebSocket：与 /users/logout 双重兜底，
             * 保证任何一条登出路径都不会在登录页残留连接
             */
            if (username != null && !username.isEmpty()) {
                SessionRegistry registry = SessionRegistry.get();
                if (registry != null) {
                    registry.closeUserSessions(username);
                }
            }
        }
        tokenCookieUtil.clearRefreshTokenCookie(response, request);
    }
}
