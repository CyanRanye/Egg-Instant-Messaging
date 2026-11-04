package com.im.pivot.interceptor;

import com.im.common.jwt.JwtVerifier;
import com.im.pivot.entity.AdminAccount;
import com.im.pivot.entity.AdminMenu;
import com.im.pivot.entity.User;
import com.im.pivot.repository.AdminAccountRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.security.AdminPrincipal;
import com.im.pivot.service.AdminMenuService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 管理端统一鉴权：身份取自 admin_user，接口权限取自菜单授权。
 */
class AdminAuthInterceptorTest {

    private JwtVerifier jwtVerifier;
    private UserRepository userRepository;
    private AdminAccountRepository adminAccountRepository;
    private AdminMenuService adminMenuService;
    private AdminAuthInterceptor interceptor;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        jwtVerifier = mock(JwtVerifier.class);
        userRepository = mock(UserRepository.class);
        adminAccountRepository = mock(AdminAccountRepository.class);
        adminMenuService = mock(AdminMenuService.class);
        interceptor = new AdminAuthInterceptor(jwtVerifier, userRepository,
                adminAccountRepository, adminMenuService);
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
        verify(adminAccountRepository, never()).findByUserId(anyLong());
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
    void rejectsUserWithoutAdminIdentity() throws Exception {
        request.addHeader("Authorization", "Bearer token");
        when(jwtVerifier.verify("token")).thenReturn("alice");
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user(7L, "alice")));
        when(adminAccountRepository.findByUserId(7L)).thenReturn(Optional.empty());

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(403, response.getStatus());
    }

    @Test
    void rejectsDisabledAdmin() throws Exception {
        request.addHeader("Authorization", "Bearer token");
        when(jwtVerifier.verify("token")).thenReturn("alice");
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user(7L, "alice")));
        when(adminAccountRepository.findByUserId(7L)).thenReturn(Optional.of(account(1L, false, 0)));

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(403, response.getStatus());
    }

    @Test
    void allowsSuperAdminAndExposesPrincipal() throws Exception {
        request.addHeader("Authorization", "Bearer token");
        request.addHeader("X-Username", "root");
        when(jwtVerifier.verify("token")).thenReturn("root");
        when(userRepository.findByUsername("root")).thenReturn(Optional.of(user(7L, "root")));
        when(adminAccountRepository.findByUserId(7L)).thenReturn(Optional.of(account(1L, true, 1)));
        when(adminMenuService.menusOf(1L, true)).thenReturn(List.of(menu("admin:monitor", "server-monitor")));

        assertTrue(interceptor.preHandle(request, response, new Object()));

        AdminPrincipal principal = (AdminPrincipal) request.getAttribute(AdminPrincipal.ATTRIBUTE);
        assertEquals("root", principal.username());
        assertTrue(principal.superAdmin());
        assertTrue(principal.permissions().contains("admin:monitor"));
    }

    @Test
    void allowsCorsPreflightWithoutToken() throws Exception {
        MockHttpServletRequest preflight = new MockHttpServletRequest("OPTIONS", "/api/admin/users");

        assertTrue(interceptor.preHandle(preflight, new MockHttpServletResponse(), new Object()));
        verify(userRepository, never()).findByUsername(anyString());
        verify(adminAccountRepository, never()).findByUserId(anyLong());
    }

    private static User user(Long id, String username) {
        User user = new User();
        user.setId(id);
        user.setUsername(username);
        return user;
    }

    private static AdminAccount account(Long id, boolean superAdmin, int status) {
        AdminAccount account = new AdminAccount();
        account.setId(id);
        account.setUserId(7L);
        account.setIsSuper(superAdmin);
        account.setStatus(status);
        return account;
    }

    private static AdminMenu menu(String permCode, String menuCode) {
        AdminMenu menu = new AdminMenu();
        menu.setPermCode(permCode);
        menu.setMenuCode(menuCode);
        return menu;
    }
}
