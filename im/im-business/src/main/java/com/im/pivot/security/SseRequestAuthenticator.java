package com.im.pivot.security;

import com.im.common.jwt.JwtVerifier;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 流式接口（SSE）专用的请求鉴权。
 *
 * <p>为什么要业务层自己验：SSE 走的是 {@code text/event-stream} 长连接，
 * 一旦把 401 交给全局异常处理器，响应头已经是 200 + event-stream，
 * 前端读流时才拿到一段错误 JSON，表现成「弹窗一直在转圈」。
 * 因此这类接口必须在写响应体之前同步把 401 吐出来。</p>
 *
 * <p>校验策略是 fail-closed：token 缺失、验签失败、网关透传的 {@code X-Username}
 * 与本地验签结果不一致，一律视为未认证。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SseRequestAuthenticator {

    private final JwtVerifier jwtVerifier;

    /**
     * @return 验证通过返回用户名；任何异常分支返回 null
     */
    public String authenticate(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            log.warn("[SSE接口拒绝] 缺少 Authorization 头");
            return null;
        }
        String username = jwtVerifier.verify(authHeader.substring(7).trim());
        if (username == null || username.isEmpty()) {
            log.warn("[SSE接口拒绝] token 无效");
            return null;
        }
        // 双保险：若网关透传了 X-Username，必须与自验结果一致，否则拒绝
        String forwarded = request.getHeader("X-Username");
        if (forwarded != null && !forwarded.isEmpty() && !forwarded.equals(username)) {
            log.warn("[SSE接口拒绝] X-Username({}) 与自验结果({}) 不一致", forwarded, username);
            return null;
        }
        return username;
    }
}
