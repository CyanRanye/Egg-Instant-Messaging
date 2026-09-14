package com.im.pivot.util;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.server.ServerHttpRequest;

/**
 * 客户端真实 IP 获取工具
 * 优先级策略：
 * 1. 网关透传的 X-Real-IP（公网部署时即真实客户端公网 IP，不可伪造）
 * 2. 若网关视角为内网 IP（内网部署，内网 IP 无地理信息），改用客户端上报的
 *    公网出口 IP（X-Client-Public-IP 头 / WebSocket cip 参数，由前端免费公网 IP 服务获取）
 * 3. X-Forwarded-For(第一个) 为空时，使用 RemoteAddress 兜底
 */
public final class IpUtils {

    private IpUtils() {
    }

    /**
     * 从 HTTP 请求中获取客户端真实 IP
     */
    public static String getClientIp(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String realIp = firstNonBlank(request.getHeader("X-Real-IP"));
        if (!isPublicIpv4(realIp)) {
            // 内网部署时网关视角是内网 IP，优先使用客户端上报的公网出口 IP
            String clientPublicIp = firstNonBlank(request.getHeader("X-Client-Public-IP"));
            if (isPublicIpv4(clientPublicIp)) {
                return clientPublicIp;
            }
        } else {
            return realIp;
        }
        String forwarded = firstNonBlank(request.getHeader("X-Forwarded-For"));
        if (forwarded != null) {
            String first = forwarded.split(",")[0].trim();
            if (!first.isEmpty()) {
                return first;
            }
        }
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? null : remote;
    }

    /**
     * 从 WebSocket 握手请求中获取客户端真实 IP
     */
    public static String getClientIp(ServerHttpRequest request) {
        if (request == null) {
            return null;
        }
        String realIp = firstNonBlank(request.getHeaders().getFirst("X-Real-IP"));
        if (!isPublicIpv4(realIp)) {
            String clientPublicIp = firstNonBlank(request.getHeaders().getFirst("X-Client-Public-IP"));
            if (isPublicIpv4(clientPublicIp)) {
                return clientPublicIp;
            }
        } else {
            return realIp;
        }
        String forwarded = firstNonBlank(request.getHeaders().getFirst("X-Forwarded-For"));
        if (forwarded != null) {
            String first = forwarded.split(",")[0].trim();
            if (!first.isEmpty()) {
                return first;
            }
        }
        if (request.getRemoteAddress() != null && request.getRemoteAddress().getAddress() != null) {
            return request.getRemoteAddress().getAddress().getHostAddress();
        }
        return null;
    }

    /**
     * 判断是否为公网 IPv4（过滤内网/保留地址，IPv6 暂不处理）
     */
    public static boolean isPublicIpv4(String ip) {
        if (ip == null || ip.indexOf(':') >= 0) {
            return false;
        }
        String[] seg = ip.split("\\.");
        if (seg.length != 4) {
            return false;
        }
        try {
            int a = Integer.parseInt(seg[0]);
            int b = Integer.parseInt(seg[1]);
            if (a <= 0 || a >= 224) {
                return false;
            }
            if (a == 10) return false;
            if (a == 127) return false;
            if (a == 169 && b == 254) return false;
            if (a == 192 && b == 168) return false;
            if (a == 172 && b >= 16 && b <= 31) return false;
            if (a == 100 && b >= 64 && b <= 127) return false;
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static String firstNonBlank(String value) {
        if (value != null) {
            String trimmed = value.trim();
            if (!trimmed.isEmpty()) {
                return trimmed;
            }
        }
        return null;
    }
}
