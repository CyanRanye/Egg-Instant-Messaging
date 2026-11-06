package com.im.pivot.service.impl;

import com.im.pivot.client.AuthClient;
import com.im.pivot.entity.User;
import com.im.pivot.repository.AdminAccountRepository;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.DndService;
import com.im.pivot.service.EimTokenService;
import com.im.pivot.service.HeartbeatService;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.OnlineUserService;
import com.im.pivot.util.TokenCookieUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 随机推荐接口：断言只走「用户名投影查询」并且实体查询只发生一次。
 */
class UserServiceRecommendTest {

    private static final String ME = "alice";

    private final UserRepository userRepository = mock(UserRepository.class);
    private final UserContactRepository userContactRepository = mock(UserContactRepository.class);
    private UserServiceImpl service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        service = new UserServiceImpl(
                userRepository,
                mock(AdminAccountRepository.class),
                userContactRepository,
                mock(AuthClient.class),
                mock(OnlineUserService.class),
                mock(EimTokenService.class),
                mock(NicknameService.class),
                mock(RedisTemplate.class),
                mock(HeartbeatService.class),
                mock(DndService.class),
                mock(IpRegionService.class),
                mock(TokenCookieUtil.class));
    }

    @Test
    void 推荐列表只走用户名投影查询并排除自己与好友() {
        when(userContactRepository.findContactUsernamesByUsername(ME))
                .thenReturn(List.of("carol"));

        Page<String> names = new PageImpl<>(
                List.of(ME, "bob", "carol", "dave"), PageRequest.of(0, 1000), 4);
        when(userRepository.findAllUsernames(any(Pageable.class))).thenReturn(names);

        when(userRepository.findByUsernameIn(anyList()))
                .thenReturn(List.of(user("bob"), user("dave")));

        Map<String, Object> result = service.recommendUsers(1, ME, 42L);

        // 关键断言：整行实体查询一次都不能发生，扫描只走投影
        verify(userRepository, never()).findAll(any(Pageable.class));
        verify(userRepository, times(1)).findAllUsernames(any(Pageable.class));
        // 当前页实体查询只发生一次（IN 查询）
        verify(userRepository, times(1)).findByUsernameIn(anyList());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> users = (List<Map<String, Object>>) result.get("users");
        assertEquals(2, users.size(), "自己和好友（carol）都应被排除");
        assertEquals(42L, result.get("seed"), "翻页种子应原样返回");
        assertTrue(users.stream().anyMatch(u -> "bob".equals(u.get("username"))));
        assertTrue(users.stream().anyMatch(u -> "dave".equals(u.get("username"))));
    }

    @Test
    void 没有可推荐用户时直接返回空列表() {
        when(userContactRepository.findContactUsernamesByUsername(ME)).thenReturn(new ArrayList<>());
        when(userRepository.findAllUsernames(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(ME), PageRequest.of(0, 1000), 1));

        Map<String, Object> result = service.recommendUsers(1, ME, 7L);

        verify(userRepository, never()).findAll(any(Pageable.class));
        verify(userRepository, never()).findByUsernameIn(anyList());
        assertEquals(List.of(), result.get("users"));
        assertEquals(7L, result.get("seed"));
    }

    private static User user(String username) {
        User user = new User();
        user.setUsername(username);
        return user;
    }
}
