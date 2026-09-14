package com.im.pivot.util;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * RefreshToken HttpOnly Cookie 工具类
 * accessToken 存前端内存（JS 变量），refreshToken 存 HttpOnly Cookie——
 * XSS 无法通过 document.cookie 读取 refreshToken，只能偷到短时 accessToken。
 * Cookie 属性说明：
 *   HttpOnly — JS 不可读，XSS 拿不到
 *   Secure — 仅 HTTPS 传输（网关 8443 为 TLS）
 *   SameSite=Lax — 拦截跨站 POST 型 CSRF，同站 fetch 不受影响
 *   Path=/ — 全站携带
 *   Max-Age=7 天 — 与 jwt.refresh-token-expiration 对齐
 *
 * 【为何改为 Spring Bean】
 *   原先这是纯静态工具类，Secure 属性写死。
 *   但 APP 端 WebView 存在两类会丢 Cookie 的场景：
 *     1. 开发阶段页面走 Vite（可能是 http://局域网IP:5173）
 *     2. 生产部署走 Nginx http://（80 端口）
 *   只要响应不是 HTTPS，浏览器/WebView 就会丢弃带 Secure 的 Set-Cookie，
 *   表现为「登录明明成功，冷启动却掉登录态」——且前端完全无感知。
 *
 *   因此 Secure 改为可配置（cookie.secure 开关 + 按请求协议自适应），
 *   默认策略：请求是 HTTPS 才加 Secure；两者不一致时可强制覆盖。
 */
@Component
public class TokenCookieUtil {
    public static final String REFRESH_TOKEN_COOKIE = "refreshToken";
    /** refreshToken 有效期（秒）：7 天 */
    private static final int REFRESH_TOKEN_MAX_AGE = 7 * 24 * 60 * 60;

    /**
     * 是否强制开启 Secure 属性。
     *  - auto（默认）：跟随请求协议，HTTPS 才加 Secure
     *  - true：始终加（生产环境走 HTTPS 时更安全）
     *  - false：始终不加（仅限内网 http 调试，存在被嗅探风险）
     */
    @Value("${cookie.secure:auto}")
    private String secureMode = "auto";

    /**
     * 下发 refreshToken HttpOnly Cookie
     */
    public void setRefreshTokenCookie(HttpServletResponse response, HttpServletRequest request, String refreshToken) {
        if (response == null || refreshToken == null || refreshToken.isEmpty()) {
            return;
        }
        response.addHeader("Set-Cookie",
                buildSetCookieString(refreshToken, REFRESH_TOKEN_MAX_AGE, resolveSecure(request)));
    }

    /**
     * 下发 refreshToken HttpOnly Cookie（无请求上下文时的兼容重载）
     *
     * 缺少请求信息时按 secureMode 的字面配置决定：
     * auto 视为开启（保守，与网关 HTTPS 的默认部署一致）。
     */
    public void setRefreshTokenCookie(HttpServletResponse response, String refreshToken) {
        if (response == null || refreshToken == null || refreshToken.isEmpty()) {
            return;
        }
        response.addHeader("Set-Cookie",
                buildSetCookieString(refreshToken, REFRESH_TOKEN_MAX_AGE, resolveSecure(null)));
    }

    /**
     * 清除 refreshToken HttpOnly Cookie（登出时调用）
     */
    public void clearRefreshTokenCookie(HttpServletResponse response, HttpServletRequest request) {
        if (response == null) {
            return;
        }
        response.addHeader("Set-Cookie", buildSetCookieString("", 0, resolveSecure(request)));
    }

    /**
     * 清除 refreshToken HttpOnly Cookie（无请求上下文时的兼容重载）
     */
    public void clearRefreshTokenCookie(HttpServletResponse response) {
        if (response == null) {
            return;
        }
        response.addHeader("Set-Cookie", buildSetCookieString("", 0, resolveSecure(null)));
    }

    /**
     * 判定本次响应是否应带 Secure 属性
     *
     * @param request 当前请求，可为 null
     * @return true 表示需要 Secure
     */
    private boolean resolveSecure(HttpServletRequest request) {
        if ("true".equalsIgnoreCase(secureMode)) {
            return true;
        }
        if ("false".equalsIgnoreCase(secureMode)) {
            return false;
        }

        // auto 模式
        if (request == null) {
            // 无上下文：保守按开启处理（与默认部署的 HTTPS 网关一致）
            return true;
        }
        // 直连：看协议
        if (request.isSecure()) {
            return true;
        }
        // 反代场景：Nginx 终止 TLS 后转发到内网 http，协议会变成 http，
        // 此时必须依赖 X-Forwarded-Proto 才能判断浏览器侧的原始协议
        String forwardedProto = request.getHeader("X-Forwarded-Proto");
        return forwardedProto != null && forwardedProto.toLowerCase().contains("https");
    }

    private String buildSetCookieString(String value, int maxAge, boolean secure) {
        StringBuilder sb = new StringBuilder();
        sb.append(REFRESH_TOKEN_COOKIE).append("=").append(value);
        sb.append("; Path=/; HttpOnly; SameSite=Lax; Max-Age=").append(maxAge);
        if (secure) {
            sb.append("; Secure");
        }
        return sb.toString();
    }
}
