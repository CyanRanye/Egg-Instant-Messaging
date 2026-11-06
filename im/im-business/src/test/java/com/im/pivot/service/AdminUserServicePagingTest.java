package com.im.pivot.service;

import com.im.common.result.PageResult;
import com.im.pivot.client.AuthClient;
import com.im.pivot.entity.User;
import com.im.pivot.repository.AdminAccountMenuRepository;
import com.im.pivot.repository.AdminAccountRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.impl.AdminUserServiceImpl;
import com.im.pivot.util.TokenCookieUtil;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P0-5：管理端用户列表改为服务端分页 + 在线状态/属地各一次批量读取。
 */
class AdminUserServicePagingTest {

    @Test
    void pageQueryUsesOneBatchForOnlineAndOneForIpRegion() {
        UserRepository userRepository = mock(UserRepository.class);
        OnlineUserService onlineUserService = mock(OnlineUserService.class);
        IpRegionService ipRegionService = mock(IpRegionService.class);

        when(userRepository.findAll(any(Pageable.class))).thenReturn(
                new PageImpl<>(List.of(user(1L, "u1"), user(2L, "u2")), PageRequest.of(0, 2), 5));
        when(onlineUserService.batchCheckOnline(any())).thenReturn(Map.of("u1", true, "u2", false));
        when(ipRegionService.batchGetByUsernames(any())).thenReturn(Map.of("u1", "广东"));

        PageResult<Map<String, Object>> result = service(userRepository, onlineUserService, ipRegionService)
                .listUsersForAdmin("admin", 1, 2, null, "id", "asc");

        assertEquals(2, result.getRecords().size());
        assertEquals(5, result.getTotal());
        assertEquals(1, result.getPage());
        assertEquals(2, result.getSize());
        assertEquals(3, result.getTotalPages());
        assertTrue((Boolean) result.getRecords().get(0).get("isOnline"));
        assertEquals("广东", result.getRecords().get(0).get("ipRegion"));

        // 每用户 2 次 Redis 的旧行为不应再出现
        verify(onlineUserService, times(1)).batchCheckOnline(any());
        verify(onlineUserService, never()).isUserOnline(anyString());
        verify(ipRegionService, times(1)).batchGetByUsernames(any());
        verify(ipRegionService, never()).getByUsername(anyString());
    }

    @Test
    void sizeIsCappedAndSortFieldIsWhitelisted() {
        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.searchUsersByKeyword(eq("alice"), any(Pageable.class))).thenReturn(
                new PageImpl<>(List.of(user(1L, "u1"))));

        service(userRepository, mock(OnlineUserService.class), mock(IpRegionService.class))
                .listUsersForAdmin("admin", 1, 500, "alice", "not-a-real-field", "desc");

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(userRepository).searchUsersByKeyword(eq("alice"), captor.capture());

        Pageable pageable = captor.getValue();
        assertEquals(100, pageable.getPageSize(), "单页上限必须收敛到 100");
        assertNotNull(pageable.getSort().getOrderFor("id"), "非法排序字段应回落到 id");
    }

    private static AdminUserServiceImpl service(UserRepository userRepository,
                                                OnlineUserService onlineUserService,
                                                IpRegionService ipRegionService) {
        return new AdminUserServiceImpl(
                userRepository,
                mock(AdminAccountRepository.class),
                mock(AdminAccountMenuRepository.class),
                mock(AuthClient.class),
                onlineUserService,
                ipRegionService,
                mock(EimTokenService.class),
                mock(NicknameService.class),
                mock(TokenCookieUtil.class));
    }

    private static User user(Long id, String username) {
        User user = new User();
        user.setId(id);
        user.setUsername(username);
        user.setNickname(username);
        user.setJoinDate(LocalDateTime.now());
        return user;
    }
}
