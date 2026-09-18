package com.im.auth.interceptor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * InternalSecretInterceptor 单元测试：验证内部共享密钥的 fail-closed 校验逻辑，
 * 覆盖正确密钥放行、错误/缺失/未配置密钥时拒绝并返回 403。
 */
class InternalSecretInterceptorTest {

    private InternalSecretInterceptor interceptor;

    @BeforeEach
    void setUp() {
        interceptor = new InternalSecretInterceptor();
    }

    private void setSecret(String secret) {
        ReflectionTestUtils.setField(interceptor, "internalSecret", secret);
    }

    @Test
    void shouldAllowWhenSecretMatches() throws Exception {
        setSecret("s3cr3t");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setRequestURI("/api/auth/login");
        request.addHeader(InternalSecretInterceptor.INTERNAL_SECRET_HEADER, "s3cr3t");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertTrue(interceptor.preHandle(request, response, null));
        assertEquals(200, response.getStatus(), "放行时不设置 403");
    }

    @Test
    void shouldRejectWhenSecretMismatch() throws Exception {
        setSecret("s3cr3t");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("GET");
        request.setRequestURI("/api/auth/login");
        request.addHeader(InternalSecretInterceptor.INTERNAL_SECRET_HEADER, "wrong-secret");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, null));
        assertEquals(403, response.getStatus());
    }

    @Test
    void shouldRejectWhenHeaderMissing() throws Exception {
        setSecret("s3cr3t");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setRequestURI("/api/auth/login");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, null));
        assertEquals(403, response.getStatus());
    }

    @Test
    void shouldRejectWhenSecretNotConfigured() throws Exception {
        setSecret("");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setRequestURI("/api/auth/login");
        request.addHeader(InternalSecretInterceptor.INTERNAL_SECRET_HEADER, "anything");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, null),
                "密钥未配置时应 fail-closed");
        assertEquals(403, response.getStatus());
    }
}