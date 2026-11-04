package com.im.pivot.service;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;

/**
 * 认证续期 / 登出服务（浏览器侧）。
 *
 * <p>安全架构：refreshToken 存 HttpOnly Cookie（浏览器请求自动携带），
 * 续期接口从 Cookie 读取 refreshToken，换取新的一对 Token，并重新下发 HttpOnly Cookie。</p>
 */
public interface AuthRefreshService {
    /**
     * 用 Cookie 中的 refreshToken 换取新的 Token 对。
     */
    Map<String, Object> refreshToken(String refreshToken,
                                            HttpServletRequest request,
                                            HttpServletResponse response);

    /**
     * 登出：清除 refreshToken HttpOnly Cookie（无鉴权，网关白名单直通）。
     *
     * <p><b>守卫</b>：只有当请求携带的 refreshToken 仍是账号记录的「最新一份」时
     * 才执行 {@code invalidate}。被顶号的旧设备、登录已轮换到新记录的其他标签页，
     * 它们的 refreshToken 与记录不匹配 —— 若不设守卫，这些设备登出会按账号维度
     * 删除记录，把「新设备的有效会话」一并杀掉。</p>
     */
    void logout(String refreshToken,
                       HttpServletRequest request,
                       HttpServletResponse response);
}
