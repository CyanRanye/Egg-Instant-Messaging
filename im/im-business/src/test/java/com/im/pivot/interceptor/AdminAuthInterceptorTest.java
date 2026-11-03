package com.im.pivot.interceptor;

import com.im.common.jwt.JwtVerifier;
import com.im.pivot.entity.User;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.security.AdminPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 管理端统一鉴权：缺失/无效 token → 401，非超级管理员 → 403，
 * 通过后把验签出的账户号写进 request attribute。
 */
class AdminAuthInterceptorTest {

    private JwtVerifier jwtVerifier;
    private UserRepository userRepository;
    private AdminAuthInterceptor interceptor;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        jwtVerifier = mock(JwtVerifier.class);
        userRepository = mock(UserRepository.class);
        interceptor = new AdminAuthInterceptor(jwtVerifier, userRepository);
        request = new MockHttpServletRequest("GET", "/api/admin/users");
        response = new MockHttpServletResponse();
    }

    @Test
    void rejectsMissingToken() throws Exception {
        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(401, response.getStatus());
    }

    @Test
    void rejectsInvalidToken() throws Exception {
        request.addHeader("Authorization", "Bearer bad-token");
        when(jwtVerifier.verify("bad-token")).thenReturn(null);

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(401, response.getStatus());
        verify(userRepository, never()).findByUsername(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void rejectsHeaderThatContradictsToken() throws Exception {
        request.addHeader("Authorization", "Bearer token");
        request.addHeader("X-Username", "someone-else");
        when(jwtVerifier.verify("token")).thenReturn("alice");

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(401, response.getStatus());
    }

    @Test
    void rejectsNonSuperAdmin() throws Exception {
        request.addHeader("Authorization", "Bearer token");
        when(jwtVerifier.verify("token")).thenReturn("alice");
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user("alice", false)));

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(403, response.getStatus());
    }

    @Test
    void rejectsUnknownUser() throws Exception {
        request.addHeader("Authorization", "Bearer token");
        when(jwtVerifier.verify("token")).thenReturn("ghost");
        when(userRepository.findByUsername("ghost")).thenReturn(Optional.empty());

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(403, response.getStatus());
    }

    @Test
    void allowsSuperAdminAndExposesPrincipal() throws Exception {
        request.addHeader("Authorization", "Bearer token");
        request.addHeader("X-Username", "root");
        when(jwtVerifier.verify("token")).thenReturn("root");
        when(userRepository.findByUsername("root")).thenReturn(Optional.of(user("root", true)));

        assertTrue(interceptor.preHandle(request, response, new Object()));

        AdminPrincipal principal = (AdminPrincipal) request.getAttribute(AdminPrincipal.ATTRIBUTE);
        assertEquals("root", principal.username());
        assertTrue(principal.superAdmin());
        assertEquals(7L, principal.userId());
    }

    @Test
    void allowsCorsPreflightWithoutToken() throws Exception {
        MockHttpServletRequest preflight = new MockHttpServletRequest("OPTIONS", "/api/admin/users");

        assertTrue(interceptor.preHandle(preflight, new MockHttpServletResponse(), new Object()));
        verify(userRepository, never()).findByUsername(org.mockito.ArgumentMatchers.anyString());
    }

    private static User user(String username, boolean superAdmin) {
        User user = new User();
        user.setId(7L);
        user.setUsername(username);
        user.setIsSuperAdmin(superAdmin);
        return user;
    }
}
