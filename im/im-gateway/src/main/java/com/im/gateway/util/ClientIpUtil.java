package com.im.gateway.util;

import org.springframework.web.server.ServerWebExchange;

/**
 * 客户端真实 IP 解析工具
 */
public final class ClientIpUtil {

    private ClientIpUtil() {
    }

    /**
     * 解析客户端真实 IP：优先取 RemoteAddress（公网时即真实客户端），
     * 若为内网（说明前面还有代理），则从 X-Forwarded-For 中取第一个公网 IP。
     */
    public static String resolveClientIp(ServerWebExchange exchange) {
        String remote = null;
        if (exchange.getRequest().getRemoteAddress() != null
                && exchange.getRequest().getRemoteAddress().getAddress() != null) {
            remote = exchange.getRequest().getRemoteAddress().getAddress().getHostAddress();
        }
        if (isPublicIp(remote)) {
            return remote;
        }
        String forwarded = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            for (String part : forwarded.split(",")) {
                String ip = part.trim();
                if (isPublicIp(ip)) {
                    return ip;
                }
            }
        }
        return remote == null ? "" : remote;
    }

    /**
     * 判断 IP 是否为公网 IPv4
     */
    private static boolean isPublicIp(String ip) {
        if (ip == null || ip.indexOf(':') >= 0) {
            return false; // IPv6 或空，不视为公网 IPv4
        }
        String[] seg = ip.split("\\.");
        if (seg.length != 4) {
            return false;
        }
        try {
            int a = Integer.parseInt(seg[0]);
            int b = Integer.parseInt(seg[1]);
            if (a <= 0 || a >= 224) return false;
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
}