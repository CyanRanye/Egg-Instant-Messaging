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
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 随机推荐接口：断言按 seed 随机页采样、查询次数有固定上限、同 seed+page 结果稳定，
 * 且仍然只走「用户名投影查询」并只做一次实体查询。
 */
class UserServiceRecommendTest {

    private static final String ME = "alice";
    /** 单次请求允许的最大投影分页查询次数（1 次首查 + 2 次补足） */
    private static final int MAX_PROBE_PAGES = 3;
    private static final long TOTAL_USERS = 1000L;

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
                mock(CaptchaService.class),
                mock(HeartbeatService.class),
                mock(DndService.class),
                mock(IpRegionService.class),
                mock(TokenCookieUtil.class));
    }

    @Test
    void 推荐列表按随机页采样并排除自己与好友() {
        when(userRepository.count()).thenReturn(TOTAL_USERS);
        when(userContactRepository.findContactUsernamesByUsername(ME))
                .thenReturn(List.of("carol"));

        // 无论落在哪一页都返回同一批账户号，验证「按页采样」而非「全量扫描」
        Page<String> names = new PageImpl<>(
                List.of(ME, "bob", "carol", "dave"), PageRequest.of(0, 20), TOTAL_USERS);
        when(userRepository.findAllUsernames(any(Pageable.class))).thenReturn(names);

        when(userRepository.findByUsernameIn(anyList()))
                .thenReturn(List.of(user("bob"), user("dave")));

        Map<String, Object> result = service.recommendUsers(1, ME, 42L);

        // 关键断言：不再循环拉取全量用户名，投影查询次数有固定上限
        verify(userRepository, times(1)).count();
        verify(userRepository, never()).findAll(any(Pageable.class));
        verify(userRepository, atLeastOnce()).findAllUsernames(any(Pageable.class));
        verify(userRepository, atMost(MAX_PROBE_PAGES)).findAllUsernames(any(Pageable.class));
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
    void 同一seed与页码落在同一批页面() {
        when(userRepository.count()).thenReturn(TOTAL_USERS);
        when(userContactRepository.findContactUsernamesByUsername(ME)).thenReturn(new ArrayList<>());
        when(userRepository.findAllUsernames(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of("bob", "dave"), PageRequest.of(0, 20), TOTAL_USERS));
        when(userRepository.findByUsernameIn(anyList()))
                .thenReturn(List.of(user("bob"), user("dave")));

        service.recommendUsers(1, ME, 2026L);

        ArgumentCaptor<Pageable> firstCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(userRepository, atLeastOnce()).findAllUsernames(firstCaptor.capture());
        List<Integer> firstPages = firstCaptor.getAllValues().stream()
                .map(Pageable::getPageNumber)
                .collect(Collectors.toList());

        clearInvocations(userRepository);

        service.recommendUsers(1, ME, 2026L);

        ArgumentCaptor<Pageable> secondCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(userRepository, atLeastOnce()).findAllUsernames(secondCaptor.capture());
        List<Integer> secondPages = secondCaptor.getAllValues().stream()
                .map(Pageable::getPageNumber)
                .collect(Collectors.toList());

        assertEquals(firstPages, secondPages, "同 seed + page 必须探测同一组页号");
    }

    @Test
    void 没有用户时直接返回空列表() {
        when(userRepository.count()).thenReturn(0L);

        Map<String, Object> result = service.recommendUsers(1, ME, 7L);

        verify(userRepository, never()).findAllUsernames(any(Pageable.class));
        verify(userRepository, never()).findByUsernameIn(anyList());
        assertEquals(List.of(), result.get("users"));
        assertEquals(7L, result.get("seed"));
    }

    @Test
    void 可推荐用户都被过滤掉时返回空列表() {
        when(userRepository.count()).thenReturn(TOTAL_USERS);
        when(userContactRepository.findContactUsernamesByUsername(ME))
                .thenReturn(List.of("carol"));
        when(userRepository.findAllUsernames(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(ME, "carol"), PageRequest.of(0, 20), TOTAL_USERS));

        Map<String, Object> result = service.recommendUsers(1, ME, 7L);

        verify(userRepository, never()).findByUsernameIn(anyList());
        assertEquals(List.of(), result.get("users"));
        assertEquals(7L, result.get("seed"));
    }

    @Test
    void 页码超过总页数时返回空列表而不是回绕() {
        when(userRepository.count()).thenReturn(TOTAL_USERS);

        // TOTAL_USERS=1000、每页 20 条 → 共 50 页；请求第 51 页必须结束，不能取模回到第 1 页
        Map<String, Object> result = service.recommendUsers(51, ME, 7L);

        verify(userRepository, never()).findAllUsernames(any(Pageable.class));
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
