package com.im.auth.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 内部服务共享密钥拦截器
 * 保护 token 签发类端点（/api/auth/login），
 * 仅允许持有 {@code auth.internal-secret} 的内部调用方（im-business Feign）访问。
 * 业务层（UserService.loginUser 等）在调用本服务前已完成密码/验证码校验，
 * 该拦截器防止攻击者绕过业务层直接访问 im-auth 无凭证签发任意用户 Token。
 */
@Slf4j
@Component
public class InternalSecretInterceptor implements HandlerInterceptor {
    public static final String INTERNAL_SECRET_HEADER = "X-Internal-Secret";

    @Value("${auth.internal-secret:}")
    private String internalSecret;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if (isSecretValid(request.getHeader(INTERNAL_SECRET_HEADER))) {
            return true;
        }
        // fail closed：密钥未配置或请求头不匹配时一律拒绝
        log.warn("[内部接口] 拒绝无有效共享密钥的访问: {} {}", request.getMethod(), request.getRequestURI());
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"error\":\"禁止访问\"}");
        return false;
    }

    private boolean isSecretValid(String provided) {
        if (internalSecret == null || internalSecret.isEmpty() || provided == null) {
            return false;
        }
        return MessageDigest.isEqual(
                internalSecret.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }
}
