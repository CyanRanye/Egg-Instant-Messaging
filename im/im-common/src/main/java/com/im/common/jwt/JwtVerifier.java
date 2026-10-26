package com.im.common.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.security.Key;
import java.util.Base64;

/**
 * JWT 本地验签（HS512）
 * 与 im-auth 签发侧使用同一 Base64 密钥，在网关/业务进程内直接完成校验，
 * 不再为每次握手或每个 HTTP 请求调用 im-auth，避免网络往返与端口消耗。
 * 验签失败（签名错误、已过期、格式非法）统一返回 null，调用方按 fail-closed 处理。
 */
public class JwtVerifier {
    private final Key signingKey;

    public JwtVerifier(String base64SecretKey) {
        this.signingKey = Keys.hmacShaKeyFor(Base64.getDecoder().decode(base64SecretKey));
    }

    /**
     * 验签并返回用户名（JWT subject）
     * @param token 不含 "Bearer " 前缀的原始 JWT
     * @return 校验通过返回 subject；否则返回 null
     */
    public String verify(String token) {
        try {
            Claims claims = Jwts.parserBuilder()
                    .setSigningKey(signingKey)
                    .build()
                    .parseClaimsJws(token)
                    .getBody();
            return claims.getSubject();
        } catch (Exception e) {
            return null;
        }
    }
}
