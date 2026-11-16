package com.im.pivot.service.impl;

import com.im.pivot.client.AuthClient;
import com.im.pivot.entity.User;
import com.im.pivot.repository.AdminAccountRepository;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.CaptchaService;
import com.im.pivot.service.DndService;
import com.im.pivot.service.EimTokenService;
import com.im.pivot.service.HeartbeatService;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.OnlineUserService;
import com.im.pivot.util.TokenCookieUtil;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P2-3 回归：常规注册不再每次 count()，首个用户仍自动成为超管。
 */
class UserServiceRegisterInitTest {

    private static final String KEY = "platform:initialized";
    private static final String USERNAME = "alice";

    private final UserRepository userRepository = mock(UserRepository.class);
    private final AdminAccountRepository adminAccountRepository = mock(AdminAccountRepository.class);
    private final RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
    private ValueOperations<String, Object> valueOps;
    private UserServiceImpl service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(userRepository.existsByUsername(USERNAME)).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            user.setId(1L);
            return user;
        });
        service = new UserServiceImpl(
                userRepository,
                adminAccountRepository,
                mock(UserContactRepository.class),
                mock(AuthClient.class),
                mock(OnlineUserService.class),
                mock(EimTokenService.class),
                mock(NicknameService.class),
                redisTemplate,
                mock(CaptchaService.class),
                mock(HeartbeatService.class),
                mock(DndService.class),
                mock(IpRegionService.class),
                mock(TokenCookieUtil.class));
    }

    private User newUser() {
        User user = new User();
        user.setUsername(USERNAME);
        user.setPassword("Bench@1234");
        return user;
    }

    /** 初始化标记已存在：常规注册零次 COUNT，也不写标记 */
    @Test
    void initializedPlatformSkipsBothCounts() {
        when(redisTemplate.hasKey(KEY)).thenReturn(true);

        User saved = service.registerUser(newUser());

        assertNotNull(saved);
        verify(userRepository, never()).count();
        verify(adminAccountRepository, never()).count();
        verify(adminAccountRepository, never()).save(any());
    }

    /** 标记缺失且用户表为空：仍创建超管并写入标记 */
    @Test
    void firstUserBecomesSuperAdminAndMarksInitialized() {
        when(redisTemplate.hasKey(KEY)).thenReturn(false);
        when(userRepository.count()).thenReturn(0L);
        when(adminAccountRepository.count()).thenReturn(0L);

        service.registerUser(newUser());

        verify(adminAccountRepository, times(1)).save(any());
        verify(valueOps, times(1)).set(KEY, "1");
    }

    /** 标记缺失但已有用户：不再查管理表，也只写标记 */
    @Test
    void existingUsersDoNotRecheckAdminTable() {
        when(redisTemplate.hasKey(KEY)).thenReturn(false);
        when(userRepository.count()).thenReturn(3L);

        service.registerUser(newUser());

        verify(adminAccountRepository, never()).count();
        verify(adminAccountRepository, never()).save(any());
        verify(valueOps, times(1)).set(KEY, "1");
    }

    /** Redis 异常按未初始化处理：回落到原 count 判断，且不阻断注册 */
    @Test
    void redisFailureFallsBackToCountsWithoutBlockingRegister() {
        when(redisTemplate.hasKey(KEY)).thenThrow(new IllegalStateException("redis down"));
        when(userRepository.count()).thenReturn(0L);
        when(adminAccountRepository.count()).thenReturn(0L);
        when(redisTemplate.opsForValue()).thenThrow(new IllegalStateException("redis down"));

        User saved = service.registerUser(newUser());

        assertNotNull(saved);
        verify(userRepository, times(1)).count();
        verify(adminAccountRepository, times(1)).count();
        // 写标记失败只记日志，注册照常成功
        verify(userRepository, times(1)).save(eq(saved));
    }
}
