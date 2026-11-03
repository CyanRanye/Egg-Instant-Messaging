package com.im.pivot.interceptor;

import com.im.common.jwt.JwtVerifier;
import com.im.pivot.entity.User;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.security.AdminPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 管理端接口统一鉴权：{@code /api/admin/**} 必须携带有效 token 且是超级管理员。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminAuthInterceptor implements HandlerInterceptor {

    private final JwtVerifier jwtVerifier;
    private final UserRepository userRepository;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        /**
         * CORS 预检不带 Authorization，放行给 Spring 的 CORS 处理器；
         * 实际请求仍会走下面的完整校验
         */
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return reject(response, HttpServletResponse.SC_UNAUTHORIZED, "缺少 Authorization 头");
        }

        String username = jwtVerifier.verify(authHeader.substring(7).trim());
        if (username == null || username.isEmpty()) {
            log.warn("[管理端拒绝] token 无效");
            return reject(response, HttpServletResponse.SC_UNAUTHORIZED, "token 无效");
        }

        /**
         * 双保险：网关透传的 X-Username 必须与自验结果一致
         */
        String forwarded = request.getHeader("X-Username");
        if (forwarded != null && !forwarded.isEmpty() && !forwarded.equals(username)) {
            log.warn("[管理端拒绝] X-Username({}) 与自验结果({}) 不一致", forwarded, username);
            return reject(response, HttpServletResponse.SC_UNAUTHORIZED, "身份不一致");
        }

        /**
         * 角色以库为准，不做本地缓存：撤权要立即生效
         */
        User user = userRepository.findByUsername(username).orElse(null);
        if (user == null || !Boolean.TRUE.equals(user.getIsSuperAdmin())) {
            log.warn("[管理端拒绝] 非超级管理员尝试访问: {}", username);
            return reject(response, HttpServletResponse.SC_FORBIDDEN, "无权访问管理端");
        }

        request.setAttribute(AdminPrincipal.ATTRIBUTE,
                AdminPrincipal.superAdmin(user.getId(), username));
        return true;
    }

    private boolean reject(HttpServletResponse response, int status, String reason) throws Exception {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"error\":\"" + reason + "\"}");
        return false;
    }
}
