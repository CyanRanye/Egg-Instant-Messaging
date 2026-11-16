package com.im.pivot.service;

import com.im.pivot.entity.Group;
import com.im.pivot.entity.GroupJoinRequest;
import com.im.pivot.entity.GroupMember;
import com.im.pivot.repository.GroupAiBotRepository;
import com.im.pivot.repository.GroupJoinRequestRepository;
import com.im.pivot.repository.GroupMemberRepository;
import com.im.pivot.repository.GroupRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.impl.GroupServiceImpl;
import com.im.pivot.storage.ObjectStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 群写路径悲观锁：handleJoinRequest / kickMember / leaveGroup 必须走 findByIdForUpdate，
 * 读路径 getGroupMembers 仍走 findById；人数按实际成员行增删维护。
 */
class GroupJoinRequestLockTest {

    private static final long GROUP_ID = 10L;
    private static final String OWNER = "owner";

    private final GroupRepository groupRepository = mock(GroupRepository.class);
    private final GroupJoinRequestRepository joinRequestRepository = mock(GroupJoinRequestRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final GroupMemberRepository groupMemberRepository = mock(GroupMemberRepository.class);

    private GroupServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new GroupServiceImpl(
                groupRepository,
                joinRequestRepository,
                userRepository,
                mock(NicknameService.class),
                mock(ObjectStorageService.class),
                groupMemberRepository,
                mock(GroupAiBotRepository.class));
    }

    @Test
    void 接受入群申请使用悲观锁并新增成员行() {
        GroupJoinRequest request = new GroupJoinRequest();
        request.setId(1L);
        request.setGroupId(GROUP_ID);
        request.setGroupOwner(OWNER);
        request.setApplicant("bob");

        Group group = group(1, "owner");
        when(joinRequestRepository.findById(1L)).thenReturn(Optional.of(request));
        when(groupRepository.findByIdForUpdate(GROUP_ID)).thenReturn(Optional.of(group));
        when(groupMemberRepository.existsByGroupIdAndUsername(GROUP_ID, "bob")).thenReturn(false);
        when(groupRepository.save(any(Group.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.handleJoinRequest(OWNER, Map.of("requestId", "1", "accept", true));

        verify(groupRepository, times(1)).findByIdForUpdate(GROUP_ID);
        verify(groupRepository, never()).findById(anyLong());
        verify(groupMemberRepository, times(1)).save(any(GroupMember.class));
        assertEquals(2, group.getTotalMembers());
        assertEquals("owner,bob", group.getMembers());
    }

    @Test
    void 踢人使用悲观锁并按实际删除行数扣减人数() {
        Group group = group(3, "owner,bob,carol");
        when(groupRepository.findByIdForUpdate(GROUP_ID)).thenReturn(Optional.of(group));
        when(groupMemberRepository.existsByGroupIdAndUsername(GROUP_ID, "bob")).thenReturn(true);
        when(groupMemberRepository.deleteByGroupIdAndUsername(GROUP_ID, "bob")).thenReturn(1L);
        when(groupRepository.save(any(Group.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.kickMember(OWNER, GROUP_ID, "bob");

        verify(groupRepository, times(1)).findByIdForUpdate(GROUP_ID);
        verify(groupRepository, never()).findById(anyLong());
        assertEquals(2, group.getTotalMembers());
        assertEquals("owner,carol", group.getMembers());
    }

    @Test
    void 退群使用悲观锁并按实际删除行数扣减人数() {
        Group group = group(2, "owner,bob");
        when(groupRepository.findByIdForUpdate(GROUP_ID)).thenReturn(Optional.of(group));
        when(groupMemberRepository.existsByGroupIdAndUsername(GROUP_ID, "bob")).thenReturn(true);
        when(groupMemberRepository.deleteByGroupIdAndUsername(GROUP_ID, "bob")).thenReturn(1L);
        when(groupRepository.save(any(Group.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.leaveGroup("bob", GROUP_ID);

        verify(groupRepository, times(1)).findByIdForUpdate(GROUP_ID);
        verify(groupRepository, never()).findById(anyLong());
        assertEquals(1, group.getTotalMembers());
    }

    @Test
    void 读路径仍使用findById不加锁() {
        Group group = group(2, "owner,alice");
        when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
        when(groupMemberRepository.findByGroupIdOrderByJoinedAtAscUsernameAsc(GROUP_ID))
                .thenReturn(List.of(member("owner"), member("alice")));
        when(groupMemberRepository.existsByGroupIdAndUsername(GROUP_ID, "alice")).thenReturn(true);
        when(userRepository.findByUsernameIn(any())).thenReturn(List.of());

        service.getGroupMembers("alice", GROUP_ID, 1, 10, null);

        verify(groupRepository, times(1)).findById(GROUP_ID);
        verify(groupRepository, never()).findByIdForUpdate(anyLong());
    }

    private static Group group(int totalMembers, String members) {
        Group group = new Group();
        group.setId(GROUP_ID);
        group.setName("group");
        group.setOwner(OWNER);
        group.setTotalMembers(totalMembers);
        group.setMembers(members);
        return group;
    }

    private static GroupMember member(String username) {
        return new GroupMember(GROUP_ID, username);
    }
}
