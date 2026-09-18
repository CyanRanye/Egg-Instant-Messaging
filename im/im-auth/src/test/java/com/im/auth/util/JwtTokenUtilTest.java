package com.im.auth.util;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Base64;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JwtTokenUtil 单元测试：验证 access/refresh token 的生成、解析、校验，
 * 以及垃圾 token、篡改 token、过期 token 的拒识。
 * 通过反射注入密钥与过期时间，仅在内存中生成 token，不触碰外部依赖。
 */
class JwtTokenUtilTest {

    private JwtTokenUtil util;
    private String base64Key;

    @BeforeEach
    void setUp() {
        // HS512 要求密钥至少 512 位（64 字节）
        byte[] keyBytes = new byte[64];
        Arrays.fill(keyBytes, (byte) 0x01);
        base64Key = Base64.getEncoder().encodeToString(keyBytes);

        util = new JwtTokenUtil();
        ReflectionTestUtils.setField(util, "secretKeyStr", base64Key);
        ReflectionTestUtils.setField(util, "accessTokenExpiration", 3_600_000L);
        ReflectionTestUtils.setField(util, "refreshTokenExpiration", 7_200_000L);
        util.init();
    }

    @Test
    void generateAccessToken_producesValidTokenWithSubject() {
        String token = util.generateAccessToken("alice");

        assertNotNull(token);
        assertTrue(util.validateToken(token), "生成的 token 应能通过校验");
        assertEquals("alice", util.getUsernameFromToken(token));
    }

    @Test
    void generateAccessAndRefreshTokens_shouldDiffer() {
        String access = util.generateAccessToken("bob");
        String refresh = util.generateRefreshToken("bob");

        assertFalse(access.isEmpty());
        assertFalse(refresh.isEmpty());
        assertTrue(!access.equals(refresh), "x access 与 refresh token 不应相同");
    }

    @Test
    void validateToken_returnsFalseForGarbage() {
        assertFalse(util.validateToken("not-a-jwt"));
        assertFalse(util.validateToken(""));
        assertFalse(util.validateToken("a.b.c"));
    }

    @Test
    void validateToken_returnsFalseForTamperedToken() {
        String token = util.generateAccessToken("carol");
        // 篡改 payload 的签名字段（token 形如 header.payload.signature）
        StringBuilder tampered = new StringBuilder(token);
        tampered.setCharAt(tampered.length() - 2,
                token.charAt(token.length() - 2) == 'a' ? 'b' : 'a');

        assertFalse(util.validateToken(tampered.toString()), "篡改签名后应校验失败");
    }

    @Test
    void validateToken_returnsNullSafe() {
        assertFalse(util.validateToken(null));
    }

    @Test
    void validateToken_returnsFalseForExpiredToken() {
        // 构造过期时间已过的 token
        JwtTokenUtil expiring = new JwtTokenUtil();
        ReflectionTestUtils.setField(expiring, "secretKeyStr", base64Key);
        ReflectionTestUtils.setField(expiring, "accessTokenExpiration", -1000L);
        expiring.init();

        String expired = expiring.generateAccessToken("dave");
        assertFalse(util.validateToken(expired), "过期 token 应校验失败");
    }
}