package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.common.result.PageResult;
import com.im.pivot.entity.Group;
import com.im.pivot.entity.GroupJoinRequest;
import com.im.pivot.entity.User;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.ConflictException;
import com.im.pivot.handler.GlobalExceptionHandler.ForbiddenException;
import com.im.pivot.handler.GlobalExceptionHandler.NotFoundException;
import com.im.pivot.handler.GlobalExceptionHandler.ServerErrorException;
import com.im.pivot.repository.GroupJoinRequestRepository;
import com.im.pivot.repository.GroupRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import com.im.pivot.util.GroupMembers;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 群聊服务：群资料、成员、加入申请、群头像。
 */
@Service
@RequiredArgsConstructor
public class GroupServiceImpl implements GroupService {
    private final GroupRepository groupRepository;
    private final GroupJoinRequestRepository joinRequestRepository;
    private final UserRepository userRepository;
    private final NicknameService nicknameService;
    private final ObjectStorageService storage;

    /**
     * 最大群聊成员数
     */
    private static final int MAX_GROUP_MEMBERS = 50;

    /**
     * 搜索最大每页条数
     */
    private static final int MAX_PAGE_SIZE = 50;

    /**
     * 群头像在对象存储中的 key 前缀（对外访问地址仍是 /uploads/group-avatars/xxx.png）
     */
    private static final String GROUP_AVATAR_PREFIX = "group-avatars/";

    /**
     * 群头像大小上限
     */
    private static final long MAX_AVATAR_SIZE = 5 * 1024 * 1024;

    private static final Pattern AVATAR_EXT_PATTERN =
            Pattern.compile("^\\.(jpg|jpeg|png|gif|webp|bmp)$", Pattern.CASE_INSENSITIVE);

    /**
     * 群信息统一映射：附带头像与群介绍（介绍取 description 字段）。
     */
    private Map<String, Object> toGroupInfo(Group group, boolean withOwnerFlag, String username) {
        Map<String, Object> groupInfo = new HashMap<>();
        groupInfo.put("id", group.getId());
        groupInfo.put("name", group.getName());
        groupInfo.put("owner", group.getOwner());
        /**
         * 群主展示名：群主账户号不变，昵称可改，前端优先显示昵称
         */
        groupInfo.put("ownerNickname", nicknameService.of(group.getOwner()));
        groupInfo.put("totalMembers", group.getTotalMembers());
        groupInfo.put("avatar", group.getAvatar());
        groupInfo.put("description", group.getDescription());
        groupInfo.put("createdAt", group.getCreatedAt());
        if (withOwnerFlag) {
            groupInfo.put("isOwner", group.getOwner().equals(username));
        }
        return groupInfo;
    }

    /** 获取用户加入的所有群聊（分页）。 */
    @Override
    public PageResult<Map<String, Object>> getMyGroups(String username, int page, int size, String keyword) {
        page = Math.max(page, 1);
        size = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        String safeKeyword = normalizeKeyword(keyword);
        PageRequest pageable = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.ASC, "id"));

        Page<Group> groupPage = safeKeyword == null
                ? groupRepository.findByMembersContaining(username, pageable)
                : groupRepository.findByMembersContainingAndNameKeyword(username, safeKeyword, pageable);

        List<Map<String, Object>> records = groupPage.getContent().stream()
                .map(group -> toGroupInfo(group, true, username))
                .collect(Collectors.toList());

        return new PageResult<>(records, groupPage.getTotalElements(), page, size, groupPage.getTotalPages());
    }

    /** 获取用户管理的群聊（分页）。 */
    @Override
    public PageResult<Map<String, Object>> getManagedGroups(String username, int page, int size, String keyword) {
        page = Math.max(page, 1);
        size = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        String safeKeyword = normalizeKeyword(keyword);
        PageRequest pageable = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.ASC, "id"));

        Page<Group> groupPage = safeKeyword == null
                ? groupRepository.findByOwner(username, pageable)
                : groupRepository.findByOwnerAndNameKeyword(username, safeKeyword, pageable);

        List<Map<String, Object>> records = groupPage.getContent().stream()
                .map(group -> toGroupInfo(group, true, username))
                .collect(Collectors.toList());

        return new PageResult<>(records, groupPage.getTotalElements(), page, size, groupPage.getTotalPages());
    }

    /** 关键字去空白，空串按“未传”处理 */
    private static String normalizeKeyword(String keyword) {
        if (keyword == null) return null;
        String trimmed = keyword.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 创建群聊。 */
    @Override
    public Map<String, Object> createGroup(String username, Map<String, Object> request) {
        String groupName = request.get("name") == null ? null : String.valueOf(request.get("name")).trim();
        String description = request.get("description") == null ? null : String.valueOf(request.get("description")).trim();

        if (groupName == null || groupName.isEmpty()) {
            throw new BusinessException("群聊名称不能为空");
        }

        if (groupRepository.findByName(groupName).isPresent()) {
            throw new ConflictException("群聊名称已存在");
        }

        /**
         * 可选：创建时直接把好友拉进群（群主本人始终在成员列表首位）
         */
        Set<String> memberSet = new LinkedHashSet<>();
        memberSet.add(username);
        Object membersObj = request.get("members");
        if (membersObj instanceof Collection<?> rawMembers) {
            for (Object item : rawMembers) {
                if (item == null) continue;
                String member = String.valueOf(item).trim();
                if (member.isEmpty() || member.equals(username)) continue;
                memberSet.add(member);
                if (memberSet.size() >= MAX_GROUP_MEMBERS) break;
            }
        }

        Group group = new Group();
        group.setName(groupName);
        group.setOwner(username);
        group.setTotalMembers(memberSet.size());
        group.setMembers(String.join(",", memberSet));
        group.setDescription(description);

        Group savedGroup = groupRepository.save(group);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "群聊创建成功");
        response.put("group", toGroupInfo(savedGroup, true, username));
        return response;
    }

    /** 群头像上传：仅群主可操作。 */
    @Override
    public Map<String, Object> uploadGroupAvatar(String username, Long groupId, MultipartFile file) {
        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent()) {
            throw new NotFoundException("群聊不存在");
        }

        Group group = groupOpt.get();
        if (!group.getOwner().equals(username)) {
            throw new ForbiddenException("只有群主可以上传群头像");
        }

        String contentType = file.getContentType();
        if (file.isEmpty()) {
            throw new BusinessException("文件为空");
        }
        if (contentType == null
                || !(contentType.startsWith("image/") || contentType.equals("application/octet-stream"))) {
            throw new BusinessException("仅支持图片文件上传");
        }
        if (file.getSize() > MAX_AVATAR_SIZE) {
            throw new BusinessException("群头像大小不能超过5MB");
        }

        String originalFilename = StorageKeys.safeName(file.getOriginalFilename());
        int lastDotIndex = originalFilename.lastIndexOf(".");
        if (lastDotIndex <= 0) {
            throw new BusinessException("文件缺少扩展名");
        }
        String fileExtension = originalFilename.substring(lastDotIndex);
        if (!AVATAR_EXT_PATTERN.matcher(fileExtension).matches()) {
            throw new BusinessException("不支持的文件类型");
        }

        String objectKey = GROUP_AVATAR_PREFIX + "g" + groupId + "_" + UUID.randomUUID()
                + fileExtension.toLowerCase();

        try {
            /**
             * 先落存储，成功后再改库，避免库里有地址但对象不存在
             */
            storage.put(objectKey, file);
        } catch (IOException e) {
            throw new ServerErrorException("群头像上传失败: " + e.getMessage(), e);
        }

        String oldKey = group.getAvatar();
        group.setAvatar(objectKey);
        groupRepository.save(group);

        /**
         * 原头像删除失败可忽略：脏数据不该影响本次上传结果
         */
        if (oldKey != null && !oldKey.isBlank() && !oldKey.equals(objectKey)) {
            try {
                storage.delete(StorageKeys.toKey(oldKey));
            } catch (IOException e) {
                System.err.println("删除旧群头像失败: " + oldKey + ", 错误: " + e.getMessage());
            }
        }

        Map<String, Object> response = new HashMap<>();
        response.put("message", "群头像上传成功");
        response.put("avatar", objectKey);
        response.put("groupId", groupId);
        return response;
    }

    /** 更新群信息。 */
    @Override
    public Map<String, Object> updateGroupInfo(String username, Long groupId, Map<String, Object> request) {
        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent()) {
            throw new NotFoundException("群聊不存在");
        }

        Group group = groupOpt.get();
        if (!group.getOwner().equals(username)) {
            throw new ForbiddenException("只有群主可以修改群信息");
        }

        if (request.containsKey("description")) {
            Object raw = request.get("description");
            String text = raw == null ? "" : String.valueOf(raw).trim();
            if (text.length() > 500) {
                text = text.substring(0, 500);
            }
            group.setDescription(text);
        }

        groupRepository.save(group);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "群信息已更新");
        response.put("group", toGroupInfo(group, true, username));
        return response;
    }

    /** 搜索群聊。 */
    @Override
    public PageResult<Map<String, Object>> searchGroups(String query, int page, int size) {
        page = Math.max(page, 1);
        size = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);

        Page<Group> groupPage = groupRepository.searchGroups(
                query, PageRequest.of(page - 1, size, Sort.by(Sort.Direction.ASC, "name")));

        List<Map<String, Object>> response = groupPage.getContent().stream().map(group -> {
            Map<String, Object> groupInfo = toGroupInfo(group, false, null);
            groupInfo.put("isFull", group.getTotalMembers() >= MAX_GROUP_MEMBERS);
            return groupInfo;
        }).collect(Collectors.toList());

        return new PageResult<>(response, groupPage.getTotalElements(), page, size, groupPage.getTotalPages());
    }

    /** 申请加入群聊。 */
    @Override
    public Map<String, Object> requestJoinGroup(String username, Long groupId) {
        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent()) {
            throw new NotFoundException("群聊不存在");
        }

        Group group = groupOpt.get();

        /**
         * 精确匹配检查成员身份（逗号分隔逐项比较，避免 sub/user 这类子串误判）
         */
        if (GroupMembers.contains(group.getMembers(), username)) {
            throw new BusinessException("您已经是该群成员");
        }

        if (group.getTotalMembers() >= MAX_GROUP_MEMBERS) {
            throw new BusinessException("群聊已满，无法申请加入");
        }

        if (joinRequestRepository.findByGroupIdAndApplicant(groupId, username).isPresent()) {
            throw new BusinessException("您已经提交过加入申请");
        }

        GroupJoinRequest joinRequest = new GroupJoinRequest();
        joinRequest.setGroupId(groupId);
        joinRequest.setGroupName(group.getName());
        joinRequest.setGroupOwner(group.getOwner());
        joinRequest.setApplicant(username);

        joinRequestRepository.save(joinRequest);

        return Collections.singletonMap("message", "加入申请已提交");
    }

    /** 获取我的申请列表。 */
    @Override
    public List<Map<String, Object>> getMyRequests(String username) {
        List<GroupJoinRequest> requests = joinRequestRepository.findByApplicant(username);

        return requests.stream()
                .filter(req -> req.getStatus() == GroupJoinRequest.Status.PENDING)
                .map(req -> {
                    Map<String, Object> requestInfo = new HashMap<>();
                    requestInfo.put("id", req.getId());
                    requestInfo.put("groupId", req.getGroupId());
                    requestInfo.put("groupName", req.getGroupName());
                    requestInfo.put("groupOwner", req.getGroupOwner());
                    requestInfo.put("groupOwnerNickname", nicknameService.of(req.getGroupOwner()));
                    /**
                     * 带上群头像，列表中可直接展示真实头像
                     */
                    requestInfo.put("groupAvatar", groupRepository.findById(req.getGroupId())
                            .map(Group::getAvatar).orElse(null));
                    requestInfo.put("createdAt", req.getCreatedAt());
                    return requestInfo;
                }).collect(Collectors.toList());
    }

    /** 获取待处理的申请列表（我管理的群聊）。 */
    @Override
    public List<Map<String, Object>> getPendingRequests(String username) {
        List<GroupJoinRequest> requests = joinRequestRepository.findByGroupOwner(username);

        return requests.stream()
                .filter(req -> req.getStatus() == GroupJoinRequest.Status.PENDING)
                .map(req -> {
                    Map<String, Object> requestInfo = new HashMap<>();
                    requestInfo.put("id", req.getId());
                    requestInfo.put("groupId", req.getGroupId());
                    requestInfo.put("groupName", req.getGroupName());
                    requestInfo.put("applicant", req.getApplicant());
                    requestInfo.put("applicantNickname", nicknameService.of(req.getApplicant()));
                    requestInfo.put("createdAt", req.getCreatedAt());
                    return requestInfo;
                }).collect(Collectors.toList());
    }

    /** 处理加入申请。 */
    @Override
    public Map<String, Object> handleJoinRequest(String username, Map<String, Object> request) {
        Long requestId = Long.parseLong(request.get("requestId").toString());
        boolean accept = (boolean) request.get("accept");

        Optional<GroupJoinRequest> requestOpt = joinRequestRepository.findById(requestId);
        if (!requestOpt.isPresent()) {
            throw new NotFoundException("申请不存在");
        }

        GroupJoinRequest joinRequest = requestOpt.get();
        if (!joinRequest.getGroupOwner().equals(username)) {
            throw new ForbiddenException("无权处理此申请");
        }

        Optional<Group> groupOpt = groupRepository.findById(joinRequest.getGroupId());
        if (!groupOpt.isPresent()) {
            throw new NotFoundException("群聊不存在");
        }

        Group group = groupOpt.get();
        if (accept) {
            if (group.getTotalMembers() >= MAX_GROUP_MEMBERS) {
                throw new BusinessException("群聊已满，无法接受申请");
            }

            /**
             * 更新群成员
             */
            String newMembers = group.getMembers() + "," + joinRequest.getApplicant();
            group.setMembers(newMembers);
            group.setTotalMembers(group.getTotalMembers() + 1);
            groupRepository.save(group);
        }

        /**
         * 删除申请记录
         */
        joinRequestRepository.delete(joinRequest);

        return Collections.singletonMap("message", accept ? "已接受加入申请" : "已拒绝加入申请");
    }

    /** 取消加入申请。 */
    @Override
    public Map<String, Object> cancelJoinRequest(String username, Long requestId) {
        Optional<GroupJoinRequest> requestOpt = joinRequestRepository.findById(requestId);
        if (!requestOpt.isPresent()) {
            throw new NotFoundException("申请不存在");
        }

        GroupJoinRequest joinRequest = requestOpt.get();
        if (!joinRequest.getApplicant().equals(username)) {
            throw new ForbiddenException("只能取消自己的申请");
        }

        joinRequestRepository.delete(joinRequest);

        return Collections.singletonMap("message", "已取消加入申请");
    }

    /** 获取群成员（分页）。 */
    @Override
    public PageResult<Map<String, Object>> getGroupMembers(String username, Long groupId,
                                                          int page, int size, String keyword) {
        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent()) {
            throw new NotFoundException("群聊不存在");
        }

        Group group = groupOpt.get();

        List<String> rawMembers = Arrays.stream(group.getMembers().split(","))
                .map(String::trim)
                .filter(member -> !member.isEmpty())
                .distinct()
                .collect(Collectors.toList());
        if (!rawMembers.contains(username)) {
            throw new ForbiddenException("您不是该群成员");
        }

        /**
         * 群主固定置顶，其余保持加入顺序（members 字符串本身就是入群顺序）
         */
        String owner = group.getOwner();
        List<String> ordered = new ArrayList<>();
        if (rawMembers.contains(owner)) {
            ordered.add(owner);
        }
        for (String member : rawMembers) {
            if (!member.equals(owner)) {
                ordered.add(member);
            }
        }

        String safeKeyword = normalizeKeyword(keyword);
        /**
         * 群成员展示名：一次取回全部成员昵称，供关键字匹配与展示共用
         */
        Map<String, String> displayNameMap = rawMembers.isEmpty()
                ? Collections.emptyMap()
                : userRepository.findByUsernameIn(rawMembers).stream()
                        .collect(Collectors.toMap(User::getUsername, User::getDisplayName, (a, b) -> a));

        List<String> filtered;
        if (safeKeyword == null) {
            filtered = ordered;
        } else {
            String lower = safeKeyword.toLowerCase();
            /**
             * 支持按昵称或账户号任意一种搜索
             */
            filtered = ordered.stream()
                    .filter(member -> member.toLowerCase().contains(lower)
                            || displayNameMap.getOrDefault(member, member).toLowerCase().contains(lower))
                    .collect(Collectors.toList());
        }

        int pageIndex = Math.max(page, 1);
        int pageSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        long total = filtered.size();
        int totalPages = (int) Math.ceil((double) total / pageSize);
        int from = Math.min((pageIndex - 1) * pageSize, filtered.size());
        int to = Math.min(from + pageSize, filtered.size());

        List<Map<String, Object>> memberList = filtered.subList(from, to).stream()
                .map(member -> {
                    Map<String, Object> memberInfo = new HashMap<>();
                    memberInfo.put("username", member);
                    memberInfo.put("nickname", displayNameMap.getOrDefault(member, member));
                    memberInfo.put("isOwner", member.equals(owner));
                    memberInfo.put("isSelf", member.equals(username));
                    return memberInfo;
                }).collect(Collectors.toList());

        return new PageResult<>(memberList, total, pageIndex, pageSize, totalPages);
    }

    /** 踢出群成员。 */
    @Override
    public Map<String, Object> kickMember(String username, Long groupId, String targetUsername) {
        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent()) {
            throw new NotFoundException("群聊不存在");
        }

        Group group = groupOpt.get();
        if (!group.getOwner().equals(username)) {
            throw new ForbiddenException("只有群主可以踢出成员");
        }

        if (!GroupMembers.contains(group.getMembers(), targetUsername)) {
            throw new BusinessException("该用户不是群成员");
        }

        if (group.getOwner().equals(targetUsername)) {
            throw new BusinessException("不能踢出群主");
        }

        /**
         * 更新成员列表：只有成员数确实减少才扣减 totalMembers，
         * 避免成员串与实际删除结果不一致导致人数漂移
         */
        String oldMembers = group.getMembers();
        String newMembers = GroupMembers.remove(oldMembers, targetUsername);
        boolean removed = GroupMembers.count(oldMembers) > GroupMembers.count(newMembers);

        group.setMembers(newMembers);
        if (removed) {
            group.setTotalMembers(Math.max(0, group.getTotalMembers() - 1));
        }
        groupRepository.save(group);

        return Collections.singletonMap("message", "成员已踢出");
    }

    /** 退出群聊。 */
    @Override
    public Map<String, Object> leaveGroup(String username, Long groupId) {
        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent()) {
            throw new NotFoundException("群聊不存在");
        }

        Group group = groupOpt.get();
        if (!GroupMembers.contains(group.getMembers(), username)) {
            throw new BusinessException("您不是该群成员");
        }

        if (group.getOwner().equals(username)) {
            /**
             * 群主退出，解散群聊
             */
            groupRepository.delete(group);
            return Collections.singletonMap("message", "群聊已解散");
        }

        /**
         * 普通成员退出：只有成员数确实减少才扣减 totalMembers
         */
        String oldMembers = group.getMembers();
        String newMembers = GroupMembers.remove(oldMembers, username);
        boolean removed = GroupMembers.count(oldMembers) > GroupMembers.count(newMembers);

        group.setMembers(newMembers);
        if (removed) {
            group.setTotalMembers(Math.max(0, group.getTotalMembers() - 1));
        }
        groupRepository.save(group);

        return Collections.singletonMap("message", "已退出群聊");
    }
}
