package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.crypto.EncryptedRequestBody;
import com.im.pivot.entity.FriendRequest;
import com.im.pivot.entity.User;
import com.im.pivot.entity.UserContact;
import com.im.pivot.repository.FriendRequestRepository;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.ContactRelationCache;
import com.im.pivot.service.OnlineUserService;
import com.im.pivot.service.UserService;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.HtmlUtils;
import java.util.*;
import java.util.stream.Collectors;
import javax.validation.Valid;
import javax.validation.constraints.Pattern;

/**
 * 联系人控制器
 */
@RestController
@RequestMapping("/api/v1/contacts")
@RequiredArgsConstructor
public class ContactController {
    private final UserRepository userRepository;
    private final FriendRequestRepository friendRequestRepository;
    private final OnlineUserService onlineUserService;
    private final UserContactRepository userContactRepository;
    private final UserService userService;
    private final ContactRelationCache contactRelationCache;

    // 搜索默认每页条数 / 最大每页条数
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 50;

    // 统一请求对象
    @Getter
    public static class ContactRequest {
        @Pattern(regexp = "^[\\u4e00-\\u9fa5a-zA-Z0-9_\\-]{3,20}$",
                message = "用户名支持中文、字母、数字、下划线和连字符，长度3-20")
        private String targetUsername;

        private Long requestId;
        private Boolean accept;

        @Pattern(regexp = "^[\\u4e00-\\u9fa5a-zA-Z0-9_\\-\\s]{1,50}$",
                message = "搜索词支持中文、字母、数字、空格和连字符")
        private String searchQuery;

        /** 搜索页码（从 1 开始），可选 */
        private Integer page;

        /** 每页条数，可选 */
        private Integer size;

        /** 联系人列表的关键字过滤（可选，传空表示不过滤） */
        private String keyword;

        public void setPage(Integer page) { this.page = page; }

        public void setSize(Integer size) { this.size = size; }

        public void setKeyword(String keyword) { this.keyword = sanitizeInput(keyword); }

        public void setTargetUsername(String targetUsername) {
            this.targetUsername = sanitizeInput(targetUsername);
        }

        public void setRequestId(Long requestId) { this.requestId = requestId; }

        public void setAccept(Boolean accept) { this.accept = accept; }

        public void setSearchQuery(String searchQuery) {
            this.searchQuery = sanitizeInput(searchQuery);
        }

        // 输入净化方法（保留中文）
        private String sanitizeInput(String input) {
            if (input == null) return null;
            // 仅移除危险字符（<>"'），保留中文和其他安全字符
            return input.replaceAll("[<>\"'\\\\]", "");
        }
    }

    /**
     * 获取联系人列表（分页）
     *
     * 请求体 { page?, size?, keyword? }，三项都可省略：
     * 省略时不传 body 也兼容（历史调用方 RemoteControl 等直接 POST 无 body）。
     *
     * 分页落在 user_contact 表上并按主键排序，保证翻页顺序稳定；
     * 命中当前页的姓名只在本页内回查 user 表，避免一次拉全量用户行。
     *
     * 返回统一分页体 PageResult：{ records, total, page, size, totalPages }
     */
    @PostMapping("/list")
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> getContactList(
            @RequestHeader("X-Username") String username,
            @RequestBody(required = false) ContactRequest request) {

        String safeUser = sanitizeUsername(username);
        if (!userRepository.existsByUsername(safeUser)) {
            return R.badRequest("用户不存在");
        }

        int page = request == null || request.getPage() == null || request.getPage() < 1 ? 1 : request.getPage();
        int size = request == null || request.getSize() == null || request.getSize() < 1
                ? DEFAULT_PAGE_SIZE : Math.min(request.getSize(), MAX_PAGE_SIZE);

        String keyword = request == null ? null : request.getKeyword();
        boolean hasKeyword = keyword != null && !keyword.trim().isEmpty();
        if (hasKeyword) {
            keyword = keyword.trim();
        }

        PageRequest pageable = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.ASC, "id"));
        Page<String> namePage = hasKeyword
                ? userContactRepository.searchContactUsernamesByUsername(safeUser, keyword, pageable)
                : userContactRepository.findContactUsernamesByUsername(safeUser, pageable);

        List<String> pageUsernames = namePage.getContent();

        // 只对本页联系人做在线状态 / 用户行查询
        Map<String, Boolean> onlineStatusMap = onlineUserService.batchCheckOnline(pageUsernames);
        Set<String> existingUsers = pageUsernames.isEmpty()
                ? Collections.emptySet()
                : userRepository.findByUsernameIn(pageUsernames).stream()
                        .map(User::getUsername)
                        .collect(Collectors.toSet());

        List<Map<String, Object>> result = new ArrayList<>();
        for (String contactName : pageUsernames) {
            // 联系人关系还在但用户已注销时跳过，避免前端渲染出空行
            if (!existingUsers.contains(contactName)) continue;
            Map<String, Object> map = new HashMap<>(4);
            map.put("username", escapeHtml(contactName));
            map.put("online", onlineStatusMap.getOrDefault(contactName, false));
            result.add(map);
        }

        return R.ok(new PageResult<>(result, namePage.getTotalElements(), page, size, namePage.getTotalPages()));
    }

    // 获取好友请求列表
    @PostMapping("/request-list")
    @EncryptedApi
    public R<?> getFriendRequestList(@RequestHeader("X-Username") String username) {
        username = sanitizeUsername(username);

        List<FriendRequest> requests = friendRequestRepository
                .findByToUserAndStatus(username, FriendRequest.Status.PENDING);

        List<Map<String, Object>> result = requests.stream()
                .map(r -> {
                    Map<String, Object> map = new HashMap<>();
                    map.put("requestId", r.getId());
                    map.put("fromUser", escapeHtml(r.getFromUser()));
                    map.put("createdAt", r.getCreatedAt());
                    return map;
                })
                .collect(Collectors.toList());

        return R.ok(result);
    }

    // 发送好友请求(黑名单检测)
    @PostMapping("/send-request")
    @EncryptedRequestBody
    public R<?> sendFriendRequest(
            @RequestHeader("X-Username") String fromUsername,
            @Valid @RequestBody ContactRequest request) {

        fromUsername = sanitizeUsername(fromUsername);
        String toUsername = request.getTargetUsername();

        if (fromUsername.equals(toUsername)) {
            return R.badRequest("不能添加自己为好友");
        }

        if (!userRepository.existsByUsername(toUsername)) {
            return R.badRequest("目标用户不存在");
        }

        Optional<User> fromUserOpt = userRepository.findByUsername(fromUsername);
        Optional<User> toUserOpt = userRepository.findByUsername(toUsername);
        if (!fromUserOpt.isPresent() || !toUserOpt.isPresent()) {
            return R.badRequest("用户不存在");
        }

        // 检查是否被对方拉黑
        if (userService.isInBlacklist(toUserOpt.get(), fromUsername)) {
            return R.badRequest("对方已将您拉黑，无法发送好友请求");
        }

        if (userContactRepository.existsByUsernameAndContactUsername(fromUsername, toUsername)) {
            return R.badRequest("已经是好友关系");
        }

        Optional<FriendRequest> existingRequest = friendRequestRepository
                .findByFromUserAndToUser(fromUsername, toUsername);

        if (existingRequest.isPresent()) {
            return R.badRequest("已发送过好友请求");
        }

        FriendRequest newRequest = new FriendRequest();
        newRequest.setFromUser(fromUsername);
        newRequest.setToUser(toUsername);
        newRequest.setStatus(FriendRequest.Status.PENDING);
        friendRequestRepository.save(newRequest);

        return R.ok(escapeHtml("好友请求已发送"));
    }

    // 处理好友请求
    @PostMapping("/handle-request")
    @EncryptedApi
    public R<Map<String, Object>> handleFriendRequest(
            @RequestHeader("X-Username") String username,
            @Valid @RequestBody ContactRequest request) {

        try {
            username = sanitizeUsername(username);

            Optional<FriendRequest> requestOpt = friendRequestRepository.findById(request.getRequestId());
            if (!requestOpt.isPresent()) {
                return R.badRequest("请求不存在");
            }

            FriendRequest friendRequest = requestOpt.get();
            if (!friendRequest.getToUser().equals(username)) {
                return R.badRequest("无权处理此请求");
            }

            if (friendRequest.getStatus() != FriendRequest.Status.PENDING) {
                return R.badRequest("请求已处理");
            }

            if (request.getAccept()) {
                // 接受请求，使用UserContact建立双向好友关系
                friendRequest.setStatus(FriendRequest.Status.ACCEPTED);

                UserContact contact1 = new UserContact();
                contact1.setUsername(friendRequest.getFromUser());
                contact1.setContactUsername(friendRequest.getToUser());
                userContactRepository.save(contact1);

                UserContact contact2 = new UserContact();
                contact2.setUsername(friendRequest.getToUser());
                contact2.setContactUsername(friendRequest.getFromUser());
                userContactRepository.save(contact2);

                contactRelationCache.invalidate(friendRequest.getFromUser(), friendRequest.getToUser());

                friendRequestRepository.delete(friendRequest);
                return R.ok(Collections.singletonMap("message", escapeHtml("好友请求已接受")));
            } else {
                // 拒绝请求
                friendRequest.setStatus(FriendRequest.Status.REJECTED);
                friendRequestRepository.delete(friendRequest);
                return R.ok(Collections.singletonMap("message", escapeHtml("好友请求已拒绝")));
            }
        } catch (Exception e) {
            return R.error("处理好友请求失败: " + e.getMessage());
        }
    }

    // 删除联系人
    @PostMapping("/delete")
    @EncryptedRequestBody
    public R<?> deleteContact(
            @RequestHeader("X-Username") String username,
            @Valid @RequestBody ContactRequest request) {

        username = sanitizeUsername(username);
        String targetUsername = request.getTargetUsername();

        if (username.equals(targetUsername)) {
            return R.badRequest("不能删除自己");
        }

        try {
            userContactRepository.deleteByUsernameAndContactUsername(username, targetUsername);
            userContactRepository.deleteByUsernameAndContactUsername(targetUsername, username);
            contactRelationCache.invalidate(username, targetUsername);
            return R.ok(escapeHtml("联系人删除成功"));
        } catch (Exception e) {
            return R.error("删除联系人失败: " + e.getMessage());
        }
    }

    // 搜索用户（真分页：SQL 层排除当前联系人的分页查询，返回分页信息）
    @PostMapping("/search")
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> searchUsers(
            @RequestHeader("X-Username") String currentUser,
            @Valid @RequestBody ContactRequest request) {

        String safeUser = sanitizeUsername(currentUser);
        String query = request.getSearchQuery();

        Optional<User> currentUserOpt = userRepository.findByUsername(safeUser);
        if (!currentUserOpt.isPresent()) {
            return R.badRequest("当前用户不存在");
        }

        int page = request.getPage() == null || request.getPage() < 1 ? 1 : request.getPage();
        int size = request.getSize() == null || request.getSize() < 1
                ? DEFAULT_PAGE_SIZE : Math.min(request.getSize(), MAX_PAGE_SIZE);

        Set<String> currentContacts = new HashSet<>(userContactRepository.findContactUsernamesByUsername(safeUser));

        Page<User> userPage = userRepository.searchUsersExcluding(
                query, currentContacts, currentContacts.isEmpty(),
                PageRequest.of(page - 1, size, Sort.by(Sort.Direction.ASC, "username")));

        // 从Redis批量查询在线状态
        Map<String, Boolean> onlineStatusMap = onlineUserService.batchCheckOnline(
                userPage.getContent().stream().map(User::getUsername).collect(Collectors.toList()));

        List<Map<String, Object>> result = userPage.getContent().stream()
                .map(u -> {
                    Map<String, Object> map = new HashMap<>();
                    map.put("username", escapeHtml(u.getUsername()));
                    map.put("online", onlineStatusMap.getOrDefault(u.getUsername(), false));
                    map.put("isCurrentUser", u.getUsername().equals(safeUser));
                    return map;
                })
                .collect(Collectors.toList());

        return R.ok(new PageResult<>(result, userPage.getTotalElements(), page, size, userPage.getTotalPages()));
    }

    // 拉黑用户
    @PostMapping("/block")
    @EncryptedRequestBody
    public R<?> blockUser(
            @RequestHeader("X-Username") String currentUser,
            @Valid @RequestBody ContactRequest request) {

        currentUser = sanitizeUsername(currentUser);
        String targetUsername = request.getTargetUsername();

        if (currentUser.equals(targetUsername)) {
            return R.badRequest("不能拉黑自己");
        }

        Optional<User> currentUserOpt = userRepository.findByUsername(currentUser);
        Optional<User> targetUserOpt = userRepository.findByUsername(targetUsername);

        if (!currentUserOpt.isPresent() || !targetUserOpt.isPresent()) {
            return R.badRequest("用户不存在");
        }

        try {
            // 1. 删除双向好友关系
            userContactRepository.deleteByUsernameAndContactUsername(currentUser, targetUsername);
            userContactRepository.deleteByUsernameAndContactUsername(targetUsername, currentUser);
            contactRelationCache.invalidate(currentUser, targetUsername);

            // 2. 添加到黑名单
            User currentUserEntity = currentUserOpt.get();
            userService.addToBlacklist(currentUserEntity, targetUsername);
            userRepository.save(currentUserEntity);

            return R.ok(escapeHtml("用户已拉黑"));
        } catch (Exception e) {
            return R.error("拉黑用户失败: " + e.getMessage());
        }
    }

    // 解除拉黑
    @PostMapping("/unblock")
    @EncryptedRequestBody
    public R<?> unblockUser(
            @RequestHeader("X-Username") String currentUser,
            @Valid @RequestBody ContactRequest request) {

        currentUser = sanitizeUsername(currentUser);
        String targetUsername = request.getTargetUsername();

        Optional<User> currentUserOpt = userRepository.findByUsername(currentUser);
        if (!currentUserOpt.isPresent()) {
            return R.badRequest("用户不存在");
        }

        try {
            User currentUserEntity = currentUserOpt.get();
            if (!userService.isInBlacklist(currentUserEntity, targetUsername)) {
                return R.badRequest("该用户不在您的黑名单中");
            }

            userService.removeFromBlacklist(currentUserEntity, targetUsername);
            userRepository.save(currentUserEntity);

            return R.ok(escapeHtml("用户已解除拉黑"));
        } catch (Exception e) {
            return R.error("解除拉黑失败: " + e.getMessage());
        }
    }

    // 获取黑名单列表
    @PostMapping("/blacklist")
    @EncryptedApi
    public R<?> getBlacklist(
            @RequestHeader("X-Username") String currentUser) {

        currentUser = sanitizeUsername(currentUser);
        Optional<User> userOpt = userRepository.findByUsername(currentUser);

        if (!userOpt.isPresent()) {
            return R.badRequest("用户不存在");
        }

        User user = userOpt.get();
        List<String> blacklist = userService.getBlacklist(user);

        List<User> blacklistedUsers = userRepository.findByUsernameIn(blacklist);
        List<Map<String, Object>> result = blacklistedUsers.stream()
                .map(u -> {
                    Map<String, Object> map = new HashMap<>();
                    map.put("username", escapeHtml(u.getUsername()));
                    map.put("avatar", escapeHtml(u.getAvatar()));
                    return map;
                })
                .collect(Collectors.toList());

        return R.ok(result);
    }

    // XSS防护：净化用户名（保留中文）
    private String sanitizeUsername(String username) {
        if (username == null) return null;
        // 移除非安全字符（<>"'），但保留中文、字母、数字、下划线和连字符
        return username.replaceAll("[<>\"'\\\\]", "");
    }

    // XSS防护：HTML转义
    private String escapeHtml(String input) {
        return input == null ? null : HtmlUtils.htmlEscape(input);
    }
}