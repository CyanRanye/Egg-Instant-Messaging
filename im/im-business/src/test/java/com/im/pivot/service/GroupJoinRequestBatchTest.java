package com.im.pivot.service;

import com.im.pivot.entity.Group;
import com.im.pivot.entity.GroupJoinRequest;
import com.im.pivot.repository.GroupAiBotRepository;
import com.im.pivot.repository.GroupJoinRequestRepository;
import com.im.pivot.repository.GroupMemberRepository;
import com.im.pivot.repository.GroupRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.impl.GroupServiceImpl;
import com.im.pivot.storage.ObjectStorageService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P1-4 回归：我的入群申请列表不再逐条查群头像，改为一次 findAllById 批量取回。
 */
class GroupJoinRequestBatchTest {

    private final GroupRepository groupRepository = mock(GroupRepository.class);
    private final GroupJoinRequestRepository joinRequestRepository = mock(GroupJoinRequestRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final NicknameService nicknameService = mock(NicknameService.class);
    private final GroupMemberRepository groupMemberRepository = mock(GroupMemberRepository.class);

    private GroupService service;

    @BeforeEach
    void setUp() {
        service = new GroupServiceImpl(
                groupRepository,
                joinRequestRepository,
                userRepository,
                nicknameService,
                mock(ObjectStorageService.class),
                groupMemberRepository,
                mock(GroupAiBotRepository.class));
    }

    private GroupJoinRequest request(long id, long groupId) {
        GroupJoinRequest request = new GroupJoinRequest();
        request.setId(id);
        request.setGroupId(groupId);
        request.setGroupName("群-" + groupId);
        request.setGroupOwner("owner");
        request.setApplicant("alice");
        request.setStatus(GroupJoinRequest.Status.PENDING);
        return request;
    }

    private Group group(long id, String avatar) {
        Group group = new Group();
        group.setId(id);
        group.setName("群-" + id);
        group.setOwner("owner");
        group.setMembers("owner");
        group.setAvatar(avatar);
        return group;
    }

    /** 10 条申请：findAllById 1 次、findById 0 次，头像照常返回 */
    @Test
    void getMyRequestsLoadsGroupsInOneBatch() {
        List<GroupJoinRequest> requests = new ArrayList<>();
        List<Group> groups = new ArrayList<>();
        for (long i = 1; i <= 10; i++) {
            requests.add(request(i, i));
            groups.add(group(i, "avatars/" + i + ".png"));
        }
        when(joinRequestRepository.findByApplicant("alice")).thenReturn(requests);
        when(groupRepository.findAllById(any())).thenReturn(groups);

        List<Map<String, Object>> result = service.getMyRequests("alice");

        assertEquals(10, result.size());
        assertEquals("avatars/1.png", result.get(0).get("groupAvatar"));
        assertEquals("群-10", result.get(9).get("groupName"));
        verify(groupRepository, times(1)).findAllById(any());
        verify(groupRepository, never()).findById(any());
    }

    /** 群已不存在时头像为 null，不抛异常 */
    @Test
    void missingGroupYieldsNullAvatar() {
        when(joinRequestRepository.findByApplicant("alice")).thenReturn(List.of(request(1, 9)));
        when(groupRepository.findAllById(any())).thenReturn(List.of());

        List<Map<String, Object>> result = service.getMyRequests("alice");

        assertEquals(1, result.size());
        assertNull(result.get(0).get("groupAvatar"));
        verify(groupRepository, times(1)).findAllById(any());
    }
}
