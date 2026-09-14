package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.pivot.entity.GroupJoinRequest;
import com.im.pivot.repository.GroupJoinRequestRepository;
import com.im.pivot.repository.GroupRepository;
import com.im.pivot.entity.Group;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 群聊控制器
 * 提供群聊相关的API接口
 */
@RestController
@RequestMapping("/api/groups")
@RequiredArgsConstructor
public class GroupController {
    private final GroupRepository groupRepository;
    private final GroupJoinRequestRepository joinRequestRepository;

    // 最大群聊成员数
    private static final int MAX_GROUP_MEMBERS = 50;

    // 搜索最大每页条数
    private static final int MAX_PAGE_SIZE = 50;

    // 获取用户加入的所有群聊
    @GetMapping("/my-groups")
    @EncryptedApi
    public R<List<Map<String, Object>>> getMyGroups(
            @RequestHeader("X-Username") String username) {
        List<Group> groups = groupRepository.findByMembersContaining(username);

        List<Map<String, Object>> response = groups.stream().map(group -> {
            Map<String, Object> groupInfo = new HashMap<>();
            groupInfo.put("id", group.getId());
            groupInfo.put("name", group.getName());
            groupInfo.put("owner", group.getOwner());
            groupInfo.put("totalMembers", group.getTotalMembers());
            groupInfo.put("description", group.getDescription());
            groupInfo.put("createdAt", group.getCreatedAt());
            groupInfo.put("isOwner", group.getOwner().equals(username));
            return groupInfo;
        }).collect(Collectors.toList());

        return R.ok(response);
    }

    // 获取用户管理的群聊
    @GetMapping("/managed-groups")
    @EncryptedApi
    public R<List<Map<String, Object>>> getManagedGroups(
            @RequestHeader("X-Username") String username) {
        List<Group> groups = groupRepository.findByOwner(username);

        List<Map<String, Object>> response = groups.stream().map(group -> {
            Map<String, Object> groupInfo = new HashMap<>();
            groupInfo.put("id", group.getId());
            groupInfo.put("name", group.getName());
            groupInfo.put("owner", group.getOwner());
            groupInfo.put("totalMembers", group.getTotalMembers());
            groupInfo.put("description", group.getDescription());
            groupInfo.put("createdAt", group.getCreatedAt());
            return groupInfo;
        }).collect(Collectors.toList());

        return R.ok(response);
    }

    // 创建群聊
    @PostMapping
    @EncryptedApi
    public R<Map<String, Object>> createGroup(
            @RequestHeader("X-Username") String username,
            @RequestBody Map<String, String> request) {
        String groupName = request.get("name");
        String description = request.get("description");

        if (groupRepository.findByName(groupName).isPresent()) {
            return R.conflict("群聊名称已存在");
        }

        Group group = new Group();
        group.setName(groupName);
        group.setOwner(username);
        group.setTotalMembers(1);
        group.setMembers(username);
        group.setDescription(description);

        Group savedGroup = groupRepository.save(group);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "群聊创建成功");
        response.put("group", savedGroup);
        return R.created(response);
    }

    // 搜索群聊（真分页，返回分页信息）
    @GetMapping("/search")
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> searchGroups(
            @RequestParam String query,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        page = Math.max(page, 1);
        size = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);

        Page<Group> groupPage = groupRepository.searchGroups(
                query, PageRequest.of(page - 1, size, Sort.by(Sort.Direction.ASC, "name")));

        List<Map<String, Object>> response = groupPage.getContent().stream().map(group -> {
            Map<String, Object> groupInfo = new HashMap<>();
            groupInfo.put("id", group.getId());
            groupInfo.put("name", group.getName());
            groupInfo.put("owner", group.getOwner());
            groupInfo.put("totalMembers", group.getTotalMembers());
            groupInfo.put("description", group.getDescription());
            groupInfo.put("isFull", group.getTotalMembers() >= MAX_GROUP_MEMBERS);
            return groupInfo;
        }).collect(Collectors.toList());

        return R.ok(new PageResult<>(response, groupPage.getTotalElements(), page, size, groupPage.getTotalPages()));
    }

    // 申请加入群聊
    @PostMapping("/join-request")
    @EncryptedApi
    public R<Map<String, Object>> requestJoinGroup(
            @RequestHeader("X-Username") String username,
            @RequestBody Map<String, Long> request) {
        Long groupId = request.get("groupId");

        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent()) {
            return R.notFound("群聊不存在");
        }

        Group group = groupOpt.get();

        // 精确匹配检查成员身份
        List<String> members = Arrays.asList(group.getMembers().split(","));
        if (members.contains(username)) {
            return R.badRequest("您已经是该群成员");
        }

        if (group.getTotalMembers() >= MAX_GROUP_MEMBERS) {
            return R.badRequest("群聊已满，无法申请加入");
        }

        if (joinRequestRepository.findByGroupIdAndApplicant(groupId, username).isPresent()) {
            return R.badRequest("您已经提交过加入申请");
        }

        GroupJoinRequest joinRequest = new GroupJoinRequest();
        joinRequest.setGroupId(groupId);
        joinRequest.setGroupName(group.getName());
        joinRequest.setGroupOwner(group.getOwner());
        joinRequest.setApplicant(username);

        joinRequestRepository.save(joinRequest);

        return R.ok(Collections.singletonMap("message", "加入申请已提交"));
    }

    // 获取我的申请列表
    @GetMapping("/my-requests")
    @EncryptedApi
    public R<List<Map<String, Object>>> getMyRequests(
            @RequestHeader("X-Username") String username) {
        List<GroupJoinRequest> requests = joinRequestRepository.findByApplicant(username);

        List<Map<String, Object>> response = requests.stream()
                .filter(req -> req.getStatus() == GroupJoinRequest.Status.PENDING)
                .map(req -> {
                    Map<String, Object> requestInfo = new HashMap<>();
                    requestInfo.put("id", req.getId());
                    requestInfo.put("groupId", req.getGroupId());
                    requestInfo.put("groupName", req.getGroupName());
                    requestInfo.put("groupOwner", req.getGroupOwner());
                    requestInfo.put("createdAt", req.getCreatedAt());
                    return requestInfo;
                }).collect(Collectors.toList());

        return R.ok(response);
    }

    // 获取待处理的申请列表（我管理的群聊）
    @GetMapping("/pending-requests")
    @EncryptedApi
    public R<List<Map<String, Object>>> getPendingRequests(
            @RequestHeader("X-Username") String username) {
        List<GroupJoinRequest> requests = joinRequestRepository.findByGroupOwner(username);

        List<Map<String, Object>> response = requests.stream()
                .filter(req -> req.getStatus() == GroupJoinRequest.Status.PENDING)
                .map(req -> {
                    Map<String, Object> requestInfo = new HashMap<>();
                    requestInfo.put("id", req.getId());
                    requestInfo.put("groupId", req.getGroupId());
                    requestInfo.put("groupName", req.getGroupName());
                    requestInfo.put("applicant", req.getApplicant());
                    requestInfo.put("createdAt", req.getCreatedAt());
                    return requestInfo;
                }).collect(Collectors.toList());

        return R.ok(response);
    }

    // 处理加入申请
    @PostMapping("/handle-request")
    @EncryptedApi
    public R<Map<String, Object>> handleJoinRequest(
            @RequestHeader("X-Username") String username,
            @RequestBody Map<String, Object> request) {
        Long requestId = Long.parseLong(request.get("requestId").toString());
        boolean accept = (boolean) request.get("accept");

        Optional<GroupJoinRequest> requestOpt = joinRequestRepository.findById(requestId);
        if (!requestOpt.isPresent()) {
            return R.notFound("申请不存在");
        }

        GroupJoinRequest joinRequest = requestOpt.get();
        if (!joinRequest.getGroupOwner().equals(username)) {
            return R.forbidden("无权处理此申请");
        }

        Optional<Group> groupOpt = groupRepository.findById(joinRequest.getGroupId());
        if (!groupOpt.isPresent()) {
            return R.notFound("群聊不存在");
        }

        Group group = groupOpt.get();
        if (accept) {
            if (group.getTotalMembers() >= MAX_GROUP_MEMBERS) {
                return R.badRequest("群聊已满，无法接受申请");
            }

            // 更新群成员
            String newMembers = group.getMembers() + "," + joinRequest.getApplicant();
            group.setMembers(newMembers);
            group.setTotalMembers(group.getTotalMembers() + 1);
            groupRepository.save(group);
        }

        // 删除申请记录
        joinRequestRepository.delete(joinRequest);

        return R.ok(Collections.singletonMap("message",
                accept ? "已接受加入申请" : "已拒绝加入申请"));
    }
    @PostMapping("/cancel-request")
    @EncryptedApi
    public R<Map<String, Object>> cancelJoinRequest(
            @RequestHeader("X-Username") String username,
            @RequestBody Map<String, Long> request) {
        Long requestId = request.get("requestId");

        Optional<GroupJoinRequest> requestOpt = joinRequestRepository.findById(requestId);
        if (!requestOpt.isPresent()) {
            return R.notFound("申请不存在");
        }

        GroupJoinRequest joinRequest = requestOpt.get();
        if (!joinRequest.getApplicant().equals(username)) {
            return R.forbidden("只能取消自己的申请");
        }

        joinRequestRepository.delete(joinRequest);

        return R.ok(Collections.singletonMap("message", "已取消加入申请"));
    }

    // 获取群成员
    @GetMapping("/{groupId}/members")
    @EncryptedApi
    public R<List<Map<String, Object>>> getGroupMembers(
            @RequestHeader("X-Username") String username,
            @PathVariable Long groupId) {

        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent()) {
            return R.notFound("群聊不存在");
        }

        Group group = groupOpt.get();

        // 修改这里
        List<String> members = Arrays.asList(group.getMembers().split(","));
        if (!members.contains(username)) {
            return R.forbidden("您不是该群成员");
        }

        List<Map<String, Object>> memberList = members.stream()
                .map(member -> {
                    Map<String, Object> memberInfo = new HashMap<>();
                    memberInfo.put("username", member);
                    memberInfo.put("isOwner", member.equals(group.getOwner()));
                    return memberInfo;
                }).collect(Collectors.toList());

        return R.ok(memberList);
    }

    // 踢出群成员
    @PostMapping("/{groupId}/kick")
    @EncryptedApi
    public R<Map<String, Object>> kickMember(
            @RequestHeader("X-Username") String username,
            @PathVariable Long groupId,
            @RequestBody Map<String, String> request) {
        String targetUsername = request.get("username");

        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent()) {
            return R.notFound("群聊不存在");
        }

        Group group = groupOpt.get();
        if (!group.getOwner().equals(username)) {
            return R.forbidden("只有群主可以踢出成员");
        }

        if (!group.getMembers().contains(targetUsername)) {
            return R.badRequest("该用户不是群成员");
        }

        if (group.getOwner().equals(targetUsername)) {
            return R.badRequest("不能踢出群主");
        }

        // 更新成员列表
        List<String> members = new ArrayList<>(Arrays.asList(group.getMembers().split(",")));
        members.remove(targetUsername);
        String newMembers = String.join(",", members);

        group.setMembers(newMembers);
        group.setTotalMembers(group.getTotalMembers() - 1);
        groupRepository.save(group);

        return R.ok(Collections.singletonMap("message", "成员已踢出"));
    }

    // 退出群聊
    @PostMapping("/{groupId}/leave")
    @EncryptedApi
    public R<Map<String, Object>> leaveGroup(
            @RequestHeader("X-Username") String username,
            @PathVariable Long groupId) {

        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent()) {
            return R.notFound("群聊不存在");
        }

        Group group = groupOpt.get();
        if (!group.getMembers().contains(username)) {
            return R.badRequest("您不是该群成员");
        }

        if (group.getOwner().equals(username)) {
            // 群主退出，解散群聊
            groupRepository.delete(group);
            return R.ok(Collections.singletonMap("message", "群聊已解散"));
        } else {
            // 普通成员退出
            List<String> members = new ArrayList<>(Arrays.asList(group.getMembers().split(",")));
            members.remove(username);
            String newMembers = String.join(",", members);

            group.setMembers(newMembers);
            group.setTotalMembers(group.getTotalMembers() - 1);
            groupRepository.save(group);

            return R.ok(Collections.singletonMap("message", "已退出群聊"));
        }
    }
}