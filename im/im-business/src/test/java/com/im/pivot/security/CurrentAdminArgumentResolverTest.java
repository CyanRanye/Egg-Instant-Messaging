package com.im.pivot.security;

import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code @CurrentAdmin} 注入：只认标注了注解的 AdminPrincipal 参数，
 * 拦截器没跑过时直接失败，而不是注入 null 静默放行。
 */
class CurrentAdminArgumentResolverTest {

    private final CurrentAdminArgumentResolver resolver = new CurrentAdminArgumentResolver();

    @Test
    void supportsOnlyAnnotatedAdminPrincipal() throws Exception {
        assertTrue(resolver.supportsParameter(parameterOf("annotated")));
        assertFalse(resolver.supportsParameter(parameterOf("plain")));
    }

    @Test
    void resolvesPrincipalFromRequestAttribute() throws Exception {
        AdminPrincipal principal = AdminPrincipal.superAdmin(1L, "root");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(AdminPrincipal.ATTRIBUTE, principal);

        Object resolved = resolver.resolveArgument(
                parameterOf("annotated"), null, new ServletWebRequest(request), null);

        assertSame(principal, resolved);
    }

    @Test
    void failsFastWhenInterceptorDidNotRun() throws Exception {
        ServletWebRequest webRequest = new ServletWebRequest(new MockHttpServletRequest());

        assertThrows(IllegalStateException.class, () -> resolver.resolveArgument(
                parameterOf("annotated"), null, webRequest, null));
    }

    private static MethodParameter parameterOf(String methodName) throws NoSuchMethodException {
        return new MethodParameter(
                Sample.class.getDeclaredMethod(methodName, AdminPrincipal.class), 0);
    }

    /** 用于构造 MethodParameter 的样本方法 */
    @SuppressWarnings("unused")
    private static class Sample {
        void annotated(@CurrentAdmin AdminPrincipal admin) {
        }

        void plain(AdminPrincipal admin) {
        }
    }
}
