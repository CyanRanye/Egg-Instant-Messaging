package com.im.pivot.service.impl;

import com.im.common.result.R;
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
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 密码哈希成本：新哈希用 cost 8，存量 cost 10 的哈希在登录成功后就地升级。
 *
 * <p>背景：HTTP 压测实测 cost 10 时单次校验约 70ms CPU，32 核在 424 RPS 登录即打满；
 * cost 8 约为其 1/4。BCrypt 的 cost 编在哈希串里，改编码器强度不会作用于存量数据，
 * 因此必须有升级路径，否则改配置对老账号毫无效果。</p>
 */
class UserServicePasswordUpgradeTest {

    private static final String USERNAME = "alice";
    private static final String PASSWORD = "Bench@1234";

    private final UserRepository userRepository = mock(UserRepository.class);
    private final OnlineUserService onlineUserService = mock(OnlineUserService.class);
    private final EimTokenService eimTokenService = mock(EimTokenService.class);
    private final AuthClient authClient = mock(AuthClient.class);
    private final RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
    private UserServiceImpl service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ValueOperations<String, Object> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenReturn(null);

        when(authClient.login(anyMap(), anyString()))
                .thenReturn(R.ok(Map.of("accessToken", "a-token", "refreshToken", "r-token")));

        service = new UserServiceImpl(
                userRepository,
                mock(AdminAccountRepository.class),
                mock(UserContactRepository.class),
                authClient,
                onlineUserService,
                eimTokenService,
                mock(NicknameService.class),
                redisTemplate,
                mock(CaptchaService.class),
                mock(HeartbeatService.class),
                mock(DndService.class),
                mock(IpRegionService.class),
                mock(TokenCookieUtil.class));
    }

    private User legacyUser() {
        User user = new User();
        user.setUsername(USERNAME);
        // 存量哈希：cost 10，模拟改造前注册的账号
        user.setPassword(new BCryptPasswordEncoder(10).encode(PASSWORD));
        return user;
    }

    @Test
    void 登录成功后把cost10存量哈希升级为cost8() {
        User user = legacyUser();
        when(userRepository.findByUsername(USERNAME)).thenReturn(Optional.of(user));

        service.loginUser(USERNAME, PASSWORD, "dev-1");

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository, atLeastOnce()).save(captor.capture());
        String saved = captor.getValue().getPassword();
        assertTrue(saved.startsWith("$2a$08$") || saved.startsWith("$2b$08$"),
                "登录后落库的哈希必须已降到 cost 8，实际: " + saved);
        assertTrue(new BCryptPasswordEncoder(8).matches(PASSWORD, saved), "升级后的哈希仍要能校验通过");
        verify(onlineUserService).userOnline(USERNAME, "dev-1");
    }

    @Test
    void 已是cost8的哈希不再重复写库() {
        User user = new User();
        user.setUsername(USERNAME);
        user.setPassword(new BCryptPasswordEncoder(8).encode(PASSWORD));
        when(userRepository.findByUsername(USERNAME)).thenReturn(Optional.of(user));

        service.loginUser(USERNAME, PASSWORD, "dev-1");

        verify(userRepository, org.mockito.Mockito.never()).save(any(User.class));
    }
}
