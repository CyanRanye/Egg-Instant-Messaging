package com.im.pivot.service;

import com.im.common.result.PageResult;
import com.im.pivot.dto.ContactRequest;
import com.im.pivot.entity.User;
import com.im.pivot.repository.FriendRequestRepository;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.impl.ContactServiceImpl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 搜索用户：好友关系只查「本页候选人」，不再把全部好友拉进内存。
 */
class ContactServiceSearchTest {

    private static final String ME = "alice";

    private final UserRepository userRepository = mock(UserRepository.class);
    private final FriendRequestRepository friendRequestRepository = mock(FriendRequestRepository.class);
    private final OnlineUserService onlineUserService = mock(OnlineUserService.class);
    private final UserContactRepository userContactRepository = mock(UserContactRepository.class);
    private final UserService userService = mock(UserService.class);
    private final ContactRelationCache contactRelationCache = mock(ContactRelationCache.class);

    private ContactServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ContactServiceImpl(userRepository, friendRequestRepository, onlineUserService,
                userContactRepository, userService, contactRelationCache);
        when(userRepository.findByUsername(ME)).thenReturn(Optional.of(user(ME)));
    }

    private User user(String name) {
        User user = new User();
        user.setUsername(name);
        user.setNickname(name);
        return user;
    }

    private ContactRequest request() {
        return request("");
    }

    private ContactRequest request(String query) {
        ContactRequest request = new ContactRequest();
        request.setSearchQuery(query);
        request.setPage(1);
        request.setSize(20);
        return request;
    }

    private Page<User> page(User... users) {
        return new PageImpl<>(List.of(users), PageRequest.of(0, 20), users.length);
    }

    /** 本页 2 个候选：只调用一次「本页候选人」查询，不再调用全量好友查询 */
    @Test
    void searchQueriesFriendRelationOnlyForCurrentPage() {
        when(userRepository.searchUsersByPrefix(eq(""), any(Pageable.class)))
                .thenReturn(page(user("bob"), user("carol")));
        when(userContactRepository.findFriendUsernamesIn(ME, List.of("bob", "carol")))
                .thenReturn(List.of("bob"));
        when(onlineUserService.batchCheckOnline(List.of("bob", "carol")))
                .thenReturn(Map.of("bob", true, "carol", false));

        PageResult<Map<String, Object>> result = service.searchUsers(ME, request());

        assertEquals(2, result.getRecords().size());
        assertTrue((Boolean) result.getRecords().get(0).get("isFriend"));
        assertFalse((Boolean) result.getRecords().get(1).get("isFriend"));
        verify(userContactRepository).findFriendUsernamesIn(ME, List.of("bob", "carol"));
        verify(userContactRepository, never()).findContactUsernamesByUsername(anyString());
    }

    /** 空页不发好友关系查询 */
    @Test
    void emptyPageSkipsFriendQuery() {
        when(userRepository.searchUsersByPrefix(eq(""), any(Pageable.class)))
                .thenReturn(page());

        PageResult<Map<String, Object>> result = service.searchUsers(ME, request());

        assertEquals(0, result.getRecords().size());
        verify(userContactRepository, never()).findFriendUsernamesIn(anyString(), any());
        verify(userContactRepository, never()).findContactUsernamesByUsername(anyString());
        verify(userRepository, never()).searchUsersByKeyword(anyString(), any());
    }

    /** 前缀没命中且是第一页、关键词长度 >= 2：回退包含匹配，保住“搜昵称中间字” */
    @Test
    void prefixMissOnFirstPageFallsBackToContains() {
        when(userRepository.searchUsersByPrefix(eq("bo"), any(Pageable.class)))
                .thenReturn(page());
        when(userRepository.searchUsersByKeyword(eq("bo"), any(Pageable.class)))
                .thenReturn(page(user("bob")));
        when(onlineUserService.batchCheckOnline(List.of("bob")))
                .thenReturn(Map.of("bob", false));
        when(userContactRepository.findFriendUsernamesIn(ME, List.of("bob")))
                .thenReturn(List.of());

        PageResult<Map<String, Object>> result = service.searchUsers(ME, request("bo"));

        assertEquals(1, result.getRecords().size());
        verify(userRepository).searchUsersByPrefix(eq("bo"), any(Pageable.class));
        verify(userRepository).searchUsersByKeyword(eq("bo"), any(Pageable.class));
    }

    /** 前缀已命中时不再跑开销更大的包含查询 */
    @Test
    void prefixHitDoesNotRunContainsQuery() {
        when(userRepository.searchUsersByPrefix(eq("bo"), any(Pageable.class)))
                .thenReturn(page(user("bob")));
        when(userContactRepository.findFriendUsernamesIn(ME, List.of("bob")))
                .thenReturn(List.of());
        when(onlineUserService.batchCheckOnline(List.of("bob")))
                .thenReturn(Map.of("bob", false));

        service.searchUsers(ME, request("bo"));

        verify(userRepository, never()).searchUsersByKeyword(anyString(), any(Pageable.class));
    }

    /** 单字前缀未命中不回退：单字包含匹配必然全表扫描，高频下会打满 DB */
    @Test
    void singleCharacterMissDoesNotFallBack() {
        when(userRepository.searchUsersByPrefix(eq("b"), any(Pageable.class)))
                .thenReturn(page());

        service.searchUsers(ME, request("b"));

        verify(userRepository, never()).searchUsersByKeyword(anyString(), any(Pageable.class));
    }
}
