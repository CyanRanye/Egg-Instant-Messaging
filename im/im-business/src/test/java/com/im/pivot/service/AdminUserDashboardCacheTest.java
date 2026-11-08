package com.im.pivot.service;

import com.im.pivot.client.AuthClient;
import com.im.pivot.entity.User;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.repository.AdminAccountMenuRepository;
import com.im.pivot.repository.AdminAccountRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.impl.AdminUserServiceImpl;
import com.im.pivot.util.TokenCookieUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 后台仪表盘聚合缓存：30 秒内重复刷新只查 1 次聚合，在线人数每次实时读取，
 * 管理端写操作后缓存失效并重新回源。
 */
class AdminUserDashboardCacheTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private AdminUserServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AdminUserServiceImpl(
                userRepository,
                mock(AdminAccountRepository.class),
                mock(AdminAccountMenuRepository.class),
                mock(AuthClient.class),
                mock(OnlineUserService.class),
                mock(IpRegionService.class),
                mock(EimTokenService.class),
                mock(NicknameService.class),
                mock(TokenCookieUtil.class));
        when(userRepository.count()).thenReturn(100L);
        when(userRepository.getAgeDistribution()).thenReturn(List.of());
        when(userRepository.countUsersByGender()).thenReturn(List.of());
        when(userRepository.countUsersByRegion()).thenReturn(List.of());
        when(userRepository.countUsersByJoinDate()).thenReturn(List.of());
    }

    @Test
    void 连续刷新只聚合一次且在线人数实时() {
        try (MockedStatic<SessionRegistry> mocked = mockStatic(SessionRegistry.class)) {
            SessionRegistry registry = mock(SessionRegistry.class);
            mocked.when(SessionRegistry::get).thenReturn(registry);
            when(registry.onlineUserCount()).thenReturn(3);

            Map<String, Object> first = service.getDashboardData();
            assertEquals(3L, first.get("onlineUsers"));
            assertEquals(100L, first.get("totalUsers"));

            when(registry.onlineUserCount()).thenReturn(7);
            Map<String, Object> second = service.getDashboardData();
            assertEquals(7L, second.get("onlineUsers"));
        }

        verify(userRepository, times(1)).count();
        verify(userRepository, times(1)).getAgeDistribution();
        verify(userRepository, times(1)).countUsersByGender();
        verify(userRepository, times(1)).countUsersByRegion();
        verify(userRepository, times(1)).countUsersByJoinDate();
    }

    @Test
    void 写操作后缓存失效并重新回源() {
        try (MockedStatic<SessionRegistry> mocked = mockStatic(SessionRegistry.class)) {
            mocked.when(SessionRegistry::get).thenReturn(mock(SessionRegistry.class));

            service.getDashboardData();

            User user = new User();
            user.setId(5L);
            user.setUsername("bob");
            user.setPassword("raw-password");
            when(userRepository.existsByUsername("bob")).thenReturn(false);
            when(userRepository.findById(5L)).thenReturn(Optional.of(user));
            when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

            service.addEmployee(user);
            service.getDashboardData();

            service.deleteEmployee(5L);
            service.getDashboardData();

            service.updateEmployee(5L, Map.of());
            service.getDashboardData();
        }

        verify(userRepository, times(4)).count();
    }
}
