package com.im.pivot.interceptor;

import com.im.common.result.R;
import com.im.pivot.client.AuthClient;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import java.util.Map;

/**
 * 文件类接口业务层 JWT 自验拦截器
 * 文件上传/下载类接口直接信任 {@code X-Username} 头（网关校验 Token 后注入），
 * 攻击者直连业务端口（绕过网关）可伪造任意 {@code X-Username} 上传/下载文件。
 * 本拦截器在业务层自验 JWT：必须携带 {@code Authorization: Bearer <token>}，
 * 通过 Feign 调 im-auth /api/auth/validate 验证，不信任网关透传的 X-Username；
 * 若透传的 X-Username 存在，要求与自验结果一致（双保险）。
 * token 缺失/无效/im-auth 调用异常一律拒绝（fail-closed），
 * 与 WebSocket 自验（AuthHandshakeInterceptor）、AI 接口（AIController.authenticate）同模式。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthInterceptor implements HandlerInterceptor {
    private final AuthClient authClient;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return reject(response, "缺少 Authorization 头");
        }

        String username;
        try {
            R<Map<String, Object>> validateResult = authClient.validate(authHeader);
            Map<String, Object> result = validateResult != null ? validateResult.getData() : null;
            username = result != null ? (String) result.get("username") : null;
        } catch (Exception e) {
            log.warn("[文件接口拒绝] token 验证异常: {}", e.getMessage());
            return reject(response, "token 验证异常");
        }
        if (username == null || username.isEmpty()) {
            log.warn("[文件接口拒绝] token 无效");
            return reject(response, "token 无效");
        }

        // 双保险：若网关透传了 X-Username，必须与自验结果一致，否则拒绝
        String forwarded = request.getHeader("X-Username");
        if (forwarded != null && !forwarded.isEmpty() && !forwarded.equals(username)) {
            log.warn("[文件接口拒绝] X-Username({}) 与自验结果({}) 不一致", forwarded, username);
            return reject(response, "身份不一致");
        }
        return true;
    }

    private boolean reject(HttpServletResponse response, String reason) throws Exception {
        log.warn("[文件接口拒绝] {}", reason);
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"error\":\"" + reason + "\"}");
        return false;
    }
}
