package com.im.auth.service;

import com.im.auth.util.JwtTokenUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * AuthService 单元测试：验证 token 校验、签发与轮换的服务层逻辑，
 * 通过 Mock JwtTokenUtil 隔离底层 JWT 实现。
 */
class AuthServiceTest {

    private JwtTokenUtil jwtTokenUtil;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        jwtTokenUtil = mock(JwtTokenUtil.class);
        authService = new AuthService(jwtTokenUtil);
    }

    @Test
    void validateToken_returnsUsernameWhenValid() {
        when(jwtTokenUtil.validateToken("valid-token")).thenReturn(true);
        when(jwtTokenUtil.getUsernameFromToken("valid-token")).thenReturn("alice");

        assertEquals("alice", authService.validateToken("valid-token"));
    }

    @Test
    void validateToken_returnsNullWhenInvalid() {
        when(jwtTokenUtil.validateToken("bad-token")).thenReturn(false);

        assertNull(authService.validateToken("bad-token"));
    }

    @Test
    void generateTokens_returnsAccessAndRefresh() {
        when(jwtTokenUtil.generateAccessToken("bob")).thenReturn("access1");
        when(jwtTokenUtil.generateRefreshToken("bob")).thenReturn("refresh1");

        Map<String, String> tokens = authService.generateTokens("bob");

        assertEquals("access1", tokens.get("accessToken"));
        assertEquals("refresh1", tokens.get("refreshToken"));
    }

    @Test
    void refreshToken_returnsRotatedTokensAndUsername() {
        String access = "new-access";
        String refresh = "new-refresh";
        when(jwtTokenUtil.validateToken("old-refresh-token")).thenReturn(true);
        when(jwtTokenUtil.getUsernameFromToken("old-refresh-token")).thenReturn("carol");
        when(jwtTokenUtil.generateAccessToken("carol")).thenReturn(access);
        when(jwtTokenUtil.generateRefreshToken("carol")).thenReturn(refresh);

        Map<String, String> result = authService.refreshToken("old-refresh-token");

        assertTrue(result != null, "有效的 refreshToken 应返回新 token 集");
        assertSame(access, result.get("accessToken"));
        assertSame(refresh, result.get("refreshToken"));
        assertEquals("carol", result.get("username"));
    }

    @Test
    void refreshToken_returnsNullWhenInvalid() {
        when(jwtTokenUtil.validateToken("expired-refresh-token")).thenReturn(false);

        assertNull(authService.refreshToken("expired-refresh-token"));
    }
}