package com.im.pivot.interceptor;

import com.im.common.jwt.JwtVerifier;
import com.im.pivot.service.EimTokenService;
import com.im.pivot.service.IpBlacklistCache;
import com.im.pivot.service.NicknameService;
import com.im.pivot.util.IpRegionUtil;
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
 * 从握手 URL 的 token 参数取出 JWT，使用共享密钥在本地验签（不依赖 im-auth）
 * 验证失败（无 token / token 无效）一律拒绝握手（fail-closed）
 * 若同时存在网关透传的 X-Username，要求与自验结果一致，不一致拒绝
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuthHandshakeInterceptor implements HandshakeInterceptor {
    private final JwtVerifier jwtVerifier;
    private final EimTokenService eimTokenService;
    private final IpBlacklistCache ipBlacklistCache;
    private final NicknameService nicknameService;
    private final com.im.pivot.repository.UserRepository userRepository;
    private final IpRegionUtil ipRegionUtil;

    /**
     * 握手前拦截 —— 业务层自验 JWT，不信任 X-Username 头
     */
    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        // 客户端真实 IP：Nginx 透传的 X-Real-IP 优先，供黑名单校验与 IP 属地共用
        String clientIp = IpUtils.getClientIp(request);

        // IP 黑名单校验（与网关同一份 Redis 数据 ip:blacklist:{ip}）。
        // WS 握手直达业务节点、不经网关，动态封禁在本层拦截；命中直接拒绝，
        // 放在最前面以省掉被封 IP 的验签开销。Redis 异常时 fail-open 放行。
        if (ipBlacklistCache.isBlocked(clientIp)) {
            log.warn("[WS握手拒绝] IP 在黑名单中: ip={}", clientIp);
            return false;
        }

        // 从握手 URL 取 JWT（前端连接串 ?token=...，网关转发时保留原 query）
        String query = request.getURI().getQuery();
        String token = extractQueryParam(query, "token");
        if (token == null || token.isEmpty()) {
            log.warn("[WS握手拒绝] 缺少 token，query={}", query);
            return false;
        }

        // 本地验签（签名/过期任一不通过即拒绝）
        String username = jwtVerifier.verify(token);
        if (username == null || username.isEmpty()) {
            log.warn("[WS握手拒绝] token 无效或已过期");
            return false;
        }

        // 双保险：若网关透传了 X-Username，必须与自验结果一致，否则拒绝
        String forwarded = request.getHeaders().getFirst("X-Username");
        if (forwarded != null && !forwarded.isEmpty() && !forwarded.equals(username)) {
            log.warn("[WS握手拒绝] X-Username({}) 与自验结果({}) 不一致", forwarded, username);
            return false;
        }
        attributes.put("username", username);
        // 合批能力协商：客户端在连接串带 batch=1 才下发合批帧，老客户端不受影响
        attributes.put("frameBatch", "1".equals(extractQueryParam(query, "batch")));
        // 顺手预热昵称缓存：握手成功后紧接着就会有消息往来，先把它放进本地缓存，
        // 首帧消息就不必再回源查库。昵称只用于展示，账户号仍是会话的唯一标识。
        attributes.put("nickname", nicknameService.of(username));
        // 头像文件名：语音房实名化成员列表需要，握手时查一次即可
        try {
            userRepository.findByUsername(username).ifPresent(user -> attributes.put("avatar", user.getAvatar()));
        } catch (Exception e) {
            log.warn("[WS握手] 读取头像失败，成员列表将用默认头像: user={}", username);
        }

        // 会话吊销校验：验签只能证明「签名有效且未过期」，证明不了「令牌还有效」。
        // 登出、被顶号、服务重启清理 token 后，accessToken 最长还有 30 分钟有效期，
        // 少了这一步就会出现「令牌已吊销但 WSS 照样连得上」。
        if (!eimTokenService.hasActiveSession(username)) {
            log.warn("[WS握手拒绝] 会话已失效（未登录/已登出/被顶号/服务重启）: username={}", username);
            return false;
        }

        // 记录客户端设备ID（顶号检测用：区分新登录设备与被顶号的旧设备）
        String deviceId = extractQueryParam(query, "did");
        if (deviceId != null && !deviceId.isEmpty()) {
            attributes.put("deviceId", deviceId);
        }

        // 记录客户端真实 IP（黑名单校验已解析过，此处复用；内网部署时改用客户端上报的公网出口 IP cip 参数）
        if (!IpUtils.isPublicIpv4(clientIp)) {
            String cip = extractQueryParam(query, "cip");
            if (IpUtils.isPublicIpv4(cip)) {
                clientIp = cip;
            }
        }
        attributes.put("ip", clientIp);
        // IP 属地（省级）：对外展示只能用属地，禁止暴露原始 IP。
        // 语音房成员列表等公开场景统一取这个值。
        attributes.put("ipRegion", ipRegionUtil.getRegion(clientIp));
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
