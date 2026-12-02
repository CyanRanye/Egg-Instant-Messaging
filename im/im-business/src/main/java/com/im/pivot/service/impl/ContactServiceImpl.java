package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.common.result.PageResult;
import com.im.pivot.dto.ContactRequest;
import com.im.pivot.entity.FriendRequest;
import com.im.pivot.entity.User;
import com.im.pivot.entity.UserContact;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.ServerErrorException;
import com.im.pivot.repository.FriendRequestRepository;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 联系人服务：好友列表、好友申请、搜索、拉黑/解除拉黑。
 */
@Service
@RequiredArgsConstructor
public class ContactServiceImpl implements ContactService {
    private final UserRepository userRepository;
    private final FriendRequestRepository friendRequestRepository;
    private final OnlineUserService onlineUserService;
    private final UserContactRepository userContactRepository;
    private final UserService userService;
    private final ContactRelationCache contactRelationCache;

    /**
     * 搜索默认每页条数 / 最大每页条数
     */
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 50;

    /** 获取联系人列表（分页）。 */
    @Override
    public PageResult<Map<String, Object>> getContactList(String username, ContactRequest request) {
        String safeUser = sanitizeUsername(username);
        if (!userRepository.existsByUsername(safeUser)) {
            throw new BusinessException("用户不存在");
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

        /**
         * 只对本页联系人做在线状态 / 用户行查询
         */
        Map<String, Boolean> onlineStatusMap = onlineUserService.batchCheckOnline(pageUsernames);
        /**
         * 账户号 -> 用户行：昵称给左侧列表展示，头像给广场好友列表用，
         * username 仍作为后续接口的定位键
         */
        Map<String, User> contactUserMap = pageUsernames.isEmpty()
                ? Collections.emptyMap()
                : userRepository.findByUsernameIn(pageUsernames).stream()
                        .collect(Collectors.toMap(User::getUsername, u -> u, (a, b) -> a));

        List<Map<String, Object>> result = new ArrayList<>();
        for (String contactName : pageUsernames) {
            /**
             * 联系人关系还在但用户已注销时跳过，避免前端渲染出空行
             */
            User contactUser = contactUserMap.get(contactName);
            if (contactUser == null) continue;
            Map<String, Object> map = new HashMap<>(6);
            map.put("username", escapeHtml(contactName));
            map.put("nickname", escapeHtml(contactUser.getDisplayName()));
            map.put("avatar", escapeHtml(contactUser.getAvatar() == null
                    ? "default_avatar.png" : contactUser.getAvatar()));
            map.put("online", onlineStatusMap.getOrDefault(contactName, false));
            result.add(map);
        }

        return new PageResult<>(result, namePage.getTotalElements(), page, size, namePage.getTotalPages());
    }

    /** 获取好友请求列表。 */
    @Override
    public List<Map<String, Object>> getFriendRequestList(String username) {
        String safeUser = sanitizeUsername(username);

        List<FriendRequest> requests = friendRequestRepository
                .findByToUserAndStatus(safeUser, FriendRequest.Status.PENDING);

        /**
         * 批量取昵称与头像，避免每条请求单独回源
         */
        List<String> fromUsers = requests.stream().map(FriendRequest::getFromUser).collect(Collectors.toList());
        List<User> fromUserEntities = fromUsers.isEmpty()
                ? Collections.emptyList()
                : userRepository.findByUsernameIn(fromUsers);
        Map<String, String> fromNicknameMap = fromUserEntities.stream()
                .collect(Collectors.toMap(User::getUsername, User::getDisplayName, (a, b) -> a));
        Map<String, String> fromAvatarMap = fromUserEntities.stream()
                .collect(Collectors.toMap(
                        User::getUsername,
                        user -> user.getAvatar() == null ? "" : user.getAvatar(),
                        (a, b) -> a));

        return requests.stream()
                .map(r -> {
                    Map<String, Object> map = new HashMap<>();
                    map.put("requestId", r.getId());
                    map.put("fromUser", escapeHtml(r.getFromUser()));
                    map.put("fromNickname", escapeHtml(fromNicknameMap.getOrDefault(r.getFromUser(), r.getFromUser())));
                    map.put("fromAvatar", fromAvatarMap.getOrDefault(r.getFromUser(), ""));
                    map.put("createdAt", r.getCreatedAt());
                    return map;
                })
                .collect(Collectors.toList());
    }

    /** 发送好友请求(黑名单检测)。 */
    @Override
    public String sendFriendRequest(String fromUsername, ContactRequest request) {
        String safeFrom = sanitizeUsername(fromUsername);
        String toUsername = request.getTargetUsername();

        if (safeFrom.equals(toUsername)) {
            throw new BusinessException("不能添加自己为好友");
        }

        if (!userRepository.existsByUsername(toUsername)) {
            throw new BusinessException("目标用户不存在");
        }

        Optional<User> fromUserOpt = userRepository.findByUsername(safeFrom);
        Optional<User> toUserOpt = userRepository.findByUsername(toUsername);
        if (!fromUserOpt.isPresent() || !toUserOpt.isPresent()) {
            throw new BusinessException("用户不存在");
        }

        /**
         * 检查是否被对方拉黑
         */
        if (userService.isInBlacklist(toUserOpt.get(), safeFrom)) {
            throw new BusinessException("对方已将您拉黑，无法发送好友请求");
        }

        if (userContactRepository.existsByUsernameAndContactUsername(safeFrom, toUsername)) {
            throw new BusinessException("已经是好友关系");
        }

        Optional<FriendRequest> existingRequest = friendRequestRepository
                .findByFromUserAndToUser(safeFrom, toUsername);

        if (existingRequest.isPresent()) {
            FriendRequest existing = existingRequest.get();
            if (existing.getStatus() == FriendRequest.Status.PENDING) {
                throw new BusinessException("已发送过好友请求");
            }
            /**
             * 历史请求已结束（曾被接受后互删好友，或曾被拒绝）：复用这条记录重新发起，
             * 否则「删好友 → 再加回来」会永远卡在「已发送过好友请求」。
             */
            existing.setStatus(FriendRequest.Status.PENDING);
            existing.setCreatedAt(LocalDateTime.now());
            friendRequestRepository.save(existing);
            return escapeHtml("好友请求已发送");
        }

        FriendRequest newRequest = new FriendRequest();
        newRequest.setFromUser(safeFrom);
        newRequest.setToUser(toUsername);
        newRequest.setStatus(FriendRequest.Status.PENDING);
        friendRequestRepository.save(newRequest);

        return escapeHtml("好友请求已发送");
    }

    /** 处理好友请求。 */
    @Override
    public Map<String, Object> handleFriendRequest(String username, ContactRequest request) {
        try {
            String safeUser = sanitizeUsername(username);

            Optional<FriendRequest> requestOpt = friendRequestRepository.findById(request.getRequestId());
            if (!requestOpt.isPresent()) {
                throw new BusinessException("请求不存在");
            }

            FriendRequest friendRequest = requestOpt.get();
            if (!friendRequest.getToUser().equals(safeUser)) {
                throw new BusinessException("无权处理此请求");
            }

            if (friendRequest.getStatus() != FriendRequest.Status.PENDING) {
                throw new BusinessException("请求已处理");
            }

            if (request.getAccept()) {
                /**
                 * 接受请求，使用UserContact建立双向好友关系
                 */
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
                return Collections.singletonMap("message", escapeHtml("好友请求已接受"));
            }

            /**
             * 拒绝请求
             */
            friendRequest.setStatus(FriendRequest.Status.REJECTED);
            friendRequestRepository.delete(friendRequest);
            return Collections.singletonMap("message", escapeHtml("好友请求已拒绝"));
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new ServerErrorException("处理好友请求失败: " + e.getMessage(), e);
        }
    }

    /** 删除联系人。 */
    @Override
    public String deleteContact(String username, ContactRequest request) {
        String safeUser = sanitizeUsername(username);
        String targetUsername = request.getTargetUsername();

        if (safeUser.equals(targetUsername)) {
            throw new BusinessException("不能删除自己");
        }

        try {
            userContactRepository.deleteByUsernameAndContactUsername(safeUser, targetUsername);
            userContactRepository.deleteByUsernameAndContactUsername(targetUsername, safeUser);
            contactRelationCache.invalidate(safeUser, targetUsername);
            return escapeHtml("联系人删除成功");
        } catch (Exception e) {
            throw new ServerErrorException("删除联系人失败: " + e.getMessage(), e);
        }
    }

    /** 搜索用户。 */
    @Override
    public PageResult<Map<String, Object>> searchUsers(String currentUser, ContactRequest request) {
        String safeUser = sanitizeUsername(currentUser);
        String query = request.getSearchQuery();

        Optional<User> currentUserOpt = userRepository.findByUsername(safeUser);
        if (!currentUserOpt.isPresent()) {
            throw new BusinessException("当前用户不存在");
        }

        int page = request.getPage() == null || request.getPage() < 1 ? 1 : request.getPage();
        int size = request.getSize() == null || request.getSize() < 1
                ? DEFAULT_PAGE_SIZE : Math.min(request.getSize(), MAX_PAGE_SIZE);

        String keyword = query == null ? "" : query.trim();
        PageRequest pageable = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.ASC, "username"));
        Page<User> userPage = userRepository.searchUsersByPrefix(keyword, pageable);
        /**
         * 前缀搜索命中不了时回退到「包含匹配」，保留“搜昵称中间字”的旧用法。
         *
         * <p>只对第一页、且关键词至少 2 个字符时回退：
         * 单字包含匹配没有任何索引可用，会退化成全表扫描，高频下容易打满 DB；
         * 单字场景用前缀匹配即可（同样能命中名字开头的字）。</p>
         */
        if (userPage.isEmpty() && page == 1 && keyword.length() >= 2) {
            userPage = userRepository.searchUsersByKeyword(keyword,
                    PageRequest.of(0, size, Sort.by(Sort.Direction.ASC, "username")));
        }

        List<String> pageUsernames = userPage.getContent().stream()
                .map(User::getUsername)
                .collect(Collectors.toList());

        /**
         * 只查本页候选人的好友关系：原实现先把全部好友拉进 HashSet，
         * 好友数量越多，搜索接口的内存与查询代价越大，而实际只用到本页几十条
         */
        Set<String> currentContacts = pageUsernames.isEmpty()
                ? Set.of()
                : new HashSet<>(userContactRepository.findFriendUsernamesIn(safeUser, pageUsernames));

        /**
         * 从Redis批量查询在线状态
         */
        Map<String, Boolean> onlineStatusMap = onlineUserService.batchCheckOnline(pageUsernames);

        /**
         * 本页范围内批量查待处理的好友请求，避免逐条回库造成 N+1
         */
        Set<String> outgoingPending = new HashSet<>();
        Set<String> incomingPending = new HashSet<>();
        if (!pageUsernames.isEmpty()) {
            friendRequestRepository
                    .findByFromUserAndToUserInAndStatus(safeUser, pageUsernames, FriendRequest.Status.PENDING)
                    .forEach(r -> outgoingPending.add(r.getToUser()));
            friendRequestRepository
                    .findByToUserAndFromUserInAndStatus(safeUser, pageUsernames, FriendRequest.Status.PENDING)
                    .forEach(r -> incomingPending.add(r.getFromUser()));
        }

        List<Map<String, Object>> result = userPage.getContent().stream()
                .map(u -> {
                    String name = u.getUsername();
                    boolean isFriend = currentContacts.contains(name);
                    Map<String, Object> map = new HashMap<>();
                    map.put("username", escapeHtml(name));
                    map.put("nickname", escapeHtml(u.getDisplayName()));
                    /**
                     * 头像：与好友列表保持一致，没设置过头像时回落默认图，
                     * 否则「添加好友」的搜索结果里所有人都是首字占位。
                     */
                    map.put("avatar", escapeHtml(u.getAvatar() == null
                            ? "default_avatar.png" : u.getAvatar()));
                    map.put("online", onlineStatusMap.getOrDefault(name, false));
                    map.put("isCurrentUser", name.equals(safeUser));
                    /**
                     * isFriend=true 时前端把「添加」按钮置灰为「已是好友」
                     */
                    map.put("isFriend", isFriend);
                    /**
                     * 我已发出、对方未处理；或对方已向我发出、等我处理
                     */
                    map.put("requestPending", !isFriend && outgoingPending.contains(name));
                    map.put("requestedMe", !isFriend && incomingPending.contains(name));
                    return map;
                })
                .collect(Collectors.toList());

        return new PageResult<>(result, userPage.getTotalElements(), page, size, userPage.getTotalPages());
    }

    /** 拉黑用户。 */
    @Override
    public String blockUser(String currentUser, ContactRequest request) {
        String safeUser = sanitizeUsername(currentUser);
        String targetUsername = request.getTargetUsername();

        if (safeUser.equals(targetUsername)) {
            throw new BusinessException("不能拉黑自己");
        }

        Optional<User> currentUserOpt = userRepository.findByUsername(safeUser);
        Optional<User> targetUserOpt = userRepository.findByUsername(targetUsername);

        if (!currentUserOpt.isPresent() || !targetUserOpt.isPresent()) {
            throw new BusinessException("用户不存在");
        }

        try {
            /**
             * 1. 删除双向好友关系
             */
            userContactRepository.deleteByUsernameAndContactUsername(safeUser, targetUsername);
            userContactRepository.deleteByUsernameAndContactUsername(targetUsername, safeUser);
            contactRelationCache.invalidate(safeUser, targetUsername);

            /**
             * 2. 添加到黑名单
             */
            User currentUserEntity = currentUserOpt.get();
            userService.addToBlacklist(currentUserEntity, targetUsername);
            userRepository.save(currentUserEntity);

            return escapeHtml("用户已拉黑");
        } catch (Exception e) {
            throw new ServerErrorException("拉黑用户失败: " + e.getMessage(), e);
        }
    }

    /** 解除拉黑。 */
    @Override
    public String unblockUser(String currentUser, ContactRequest request) {
        String safeUser = sanitizeUsername(currentUser);
        String targetUsername = request.getTargetUsername();

        Optional<User> currentUserOpt = userRepository.findByUsername(safeUser);
        if (!currentUserOpt.isPresent()) {
            throw new BusinessException("用户不存在");
        }

        try {
            User currentUserEntity = currentUserOpt.get();
            if (!userService.isInBlacklist(currentUserEntity, targetUsername)) {
                throw new BusinessException("该用户不在您的黑名单中");
            }

            userService.removeFromBlacklist(currentUserEntity, targetUsername);
            userRepository.save(currentUserEntity);

            return escapeHtml("用户已解除拉黑");
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new ServerErrorException("解除拉黑失败: " + e.getMessage(), e);
        }
    }

    /** 获取黑名单列表。 */
    @Override
    public List<Map<String, Object>> getBlacklist(String currentUser) {
        String safeUser = sanitizeUsername(currentUser);
        Optional<User> userOpt = userRepository.findByUsername(safeUser);

        if (!userOpt.isPresent()) {
            throw new BusinessException("用户不存在");
        }

        List<String> blacklist = userService.getBlacklist(userOpt.get());

        return userRepository.findByUsernameIn(blacklist).stream()
                .map(u -> {
                    Map<String, Object> map = new HashMap<>();
                    map.put("username", escapeHtml(u.getUsername()));
                    map.put("nickname", escapeHtml(u.getDisplayName()));
                    map.put("avatar", escapeHtml(u.getAvatar()));
                    return map;
                })
                .collect(Collectors.toList());
    }

    /**
     * XSS防护：净化用户名（保留中文）
     */
    private String sanitizeUsername(String username) {
        if (username == null) return null;
        /**
         * 移除非安全字符（<>"'），但保留中文、字母、数字、下划线和连字符
         */
        return username.replaceAll("[<>\"'\\\\]", "");
    }

    /**
     * XSS防护：HTML转义
     */
    private String escapeHtml(String input) {
        return input == null ? null : HtmlUtils.htmlEscape(input);
    }
}
