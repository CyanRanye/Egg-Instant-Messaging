package com.im.pivot.interceptor;

import com.im.common.result.R;
import com.im.pivot.client.AuthClient;
import com.im.pivot.util.IpUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import java.util.Map;

/**
 * 认证握手拦截器
 * 业务层自验 JWT：不信任网关透传的 X-Username 请求头
 * 从握手 URL 的 token 参数取出 JWT，通过 Feign 调用 im-auth /api/auth/validate 验证
 * 验证失败（无 token / token 无效 / im-auth 调用异常）一律拒绝握手（fail-closed）
 * 若同时存在网关透传的 X-Username，要求与自验结果一致，不一致拒绝
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuthHandshakeInterceptor implements HandshakeInterceptor {
    private final AuthClient authClient;

    /**
     * 握手前拦截 —— 业务层自验 JWT，不信任 X-Username 头
     */
    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        // 从握手 URL 取 JWT（前端连接串 ?token=...，网关转发时保留原 query）
        String query = request.getURI().getQuery();
        String token = extractQueryParam(query, "token");
        if (token == null || token.isEmpty()) {
            log.warn("[WS握手拒绝] 缺少 token，query={}", query);
            return false;
        }

        // 自验 JWT（Feign 调 im-auth；token 无效或调用异常时抛异常 → fail-closed）
        String username;
        try {
            R<Map<String, Object>> validateResult = authClient.validate("Bearer " + token);
            Map<String, Object> result = validateResult != null ? validateResult.getData() : null;
            username = result != null ? (String) result.get("username") : null;
        } catch (Exception e) {
            log.warn("[WS握手拒绝] token 验证失败: {}", e.getMessage());
            return false;
        }
        if (username == null || username.isEmpty()) {
            log.warn("[WS握手拒绝] token 验证通过但未返回 username");
            return false;
        }

        // 双保险：若网关透传了 X-Username，必须与自验结果一致，否则拒绝
        String forwarded = request.getHeaders().getFirst("X-Username");
        if (forwarded != null && !forwarded.isEmpty() && !forwarded.equals(username)) {
            log.warn("[WS握手拒绝] X-Username({}) 与自验结果({}) 不一致", forwarded, username);
            return false;
        }
        attributes.put("username", username);

        // 记录客户端设备ID（顶号检测用：区分新登录设备与被顶号的旧设备）
        String deviceId = extractQueryParam(query, "did");
        if (deviceId != null && !deviceId.isEmpty()) {
            attributes.put("deviceId", deviceId);
        }

        // 记录客户端真实 IP（网关 X-Real-IP 透传；内网部署时改用客户端上报的公网出口 IP cip 参数）
        String clientIp = IpUtils.getClientIp(request);
        if (!IpUtils.isPublicIpv4(clientIp)) {
            String cip = extractQueryParam(query, "cip");
            if (IpUtils.isPublicIpv4(cip)) {
                clientIp = cip;
            }
        }
        attributes.put("ip", clientIp);
        return true;
    }

    /**
     * 握手后拦截
     */
    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
    }

    /**
     * 从查询字符串中提取指定参数的值
     */
    private String extractQueryParam(String query, String param) {
        if (query == null) return null;
        String[] pairs = query.split("&");
        for (String pair : pairs) {
            int idx = pair.indexOf("=");
            if (idx > 0 && pair.substring(0, idx).equals(param)) {
                return pair.substring(idx + 1);
            }
        }
        return null;
    }
}
