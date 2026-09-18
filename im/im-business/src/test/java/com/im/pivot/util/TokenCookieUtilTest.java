package com.im.pivot.util;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * TokenCookieUtil 单元测试：验证 refreshToken HttpOnly Cookie 的构建，
 * 覆盖 Secure 属性自适应（auto/强制开启/关闭）、反代头回退、登出清除与空值保护。
 */
class TokenCookieUtilTest {

    private TokenCookieUtil util;
    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        util = new TokenCookieUtil();
        response = new MockHttpServletResponse();
    }

    private void secureMode(String mode) {
        ReflectionTestUtils.setField(util, "secureMode", mode);
    }

    private MockHttpServletRequest httpsRequest() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setSecure(true);
        return req;
    }

    private MockHttpServletRequest httpRequestViaHttpsProxy() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setSecure(false);
        req.addHeader("X-Forwarded-Proto", "https");
        return req;
    }

    @Test
    void buildsHttpOnlyLaxCookie() {
        util.setRefreshTokenCookie(response, httpsRequest(), "rt1");

        String setCookie = response.getHeader("Set-Cookie");
        assertTrue(setCookie.contains("refreshToken=rt1"));
        assertTrue(setCookie.contains("Path=/"));
        assertTrue(setCookie.contains("HttpOnly"));
        assertTrue(setCookie.contains("SameSite=Lax"));
    }

    @Test
    void secure_autoAddsSecureOnHttpsRequest() {
        util.setRefreshTokenCookie(response, httpsRequest(), "rt1");
        assertTrue(response.getHeader("Set-Cookie").contains("Secure"));
    }

    @Test
    void secure_autoUsesXForwardedProtoWhenBehindProxy() {
        util.setRefreshTokenCookie(response, httpRequestViaHttpsProxy(), "rt1");
        assertTrue(response.getHeader("Set-Cookie").contains("Secure"));
    }

    @Test
    void secure_autoOmitsSecureOnPlainHttpRequest() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setSecure(false);
        util.setRefreshTokenCookie(response, req, "rt1");
        assertFalse(response.getHeader("Set-Cookie").contains("Secure"));
    }

    @Test
    void secure_forcedTrueAlwaysAddsSecure() {
        secureMode("true");
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setSecure(false);
        util.setRefreshTokenCookie(response, req, "rt1");
        assertTrue(response.getHeader("Set-Cookie").contains("Secure"));
    }

    @Test
    void secure_forcedFalseOmitsSecureEvenOnHttps() {
        secureMode("false");
        util.setRefreshTokenCookie(response, httpsRequest(), "rt1");
        assertFalse(response.getHeader("Set-Cookie").contains("Secure"));
    }

    @Test
    void clearRefreshToken_setsExpiredCookie() {
        util.clearRefreshTokenCookie(response, httpsRequest());
        String setCookie = response.getHeader("Set-Cookie");
        assertTrue(setCookie.contains("refreshToken="));
        assertTrue(setCookie.contains("Max-Age=0"));
    }

    @Test
    void ignoresNullOrEmptyValue() {
        util.setRefreshTokenCookie(response, httpsRequest(), null);
        util.setRefreshTokenCookie(response, httpsRequest(), "");
        util.setRefreshTokenCookie(null, httpsRequest(), "rt1");
        assertEquals(null, response.getHeader("Set-Cookie"));
    }
}