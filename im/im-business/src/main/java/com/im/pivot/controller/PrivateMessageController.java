package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.pivot.repository.PrivateMessageRepository;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.entity.PrivateMessage;
import com.im.pivot.entity.User;
import com.im.pivot.service.IpRegionService;
import com.im.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 私聊消息控制器
 */
@RestController
@RequestMapping("/api/v1/private-messages")
@RequiredArgsConstructor
public class PrivateMessageController {
    private final PrivateMessageRepository messageRepository;
    private final UserContactRepository userContactRepository;
    private final UserRepository userRepository;
    private final IpRegionService ipRegionService;

    private static final int DEFAULT_PAGE_SIZE = 10;

    // 获取与指定联系人的聊天历史（分页）
    @GetMapping("/history")
    @EncryptedApi
    public R<?> getChatHistory(
            @RequestHeader("X-Username") String username,
            @RequestParam Long contactId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {

        Long userId = getUserId(username);
        if (userId == null) return R.badRequest("用户不存在");

        size = Math.min(size, 50);
        Pageable pageable = PageRequest.of(page, size);

        Page<PrivateMessage> messagePage = messageRepository.findConversationByPage(userId, contactId, pageable);
        Map<Long, String> usernameCache = buildUsernameCache(messagePage.getContent());

        Map<String, Object> response = new HashMap<>();
        response.put("content", messagePage.getContent().stream()
                .map(msg -> convertToMap(msg, usernameCache)).collect(Collectors.toList()));
        response.put("totalElements", messagePage.getTotalElements());
        response.put("totalPages", messagePage.getTotalPages());
        response.put("currentPage", messagePage.getNumber());
        response.put("pageSize", messagePage.getSize());
        response.put("hasNext", messagePage.hasNext());
        response.put("hasPrevious", messagePage.hasPrevious());

        return R.ok(response);
    }

    // 获取更早的历史消息（上拉加载）
    @GetMapping("/history/older")
    @EncryptedApi
    public R<?> getOlderMessages(
            @RequestHeader("X-Username") String username,
            @RequestParam Long contactId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime beforeTime,
            @RequestParam(required = false) Long lastDisplayedId,
            @RequestParam(defaultValue = "10") int size) {

        Long userId = getUserId(username);
        if (userId == null) return R.badRequest("用户不存在");

        size = Math.min(size, 50);
        Pageable pageable = PageRequest.of(0, size);

        List<PrivateMessage> olderMessages;
        if (lastDisplayedId != null) {
            olderMessages = messageRepository.findConversationBeforeTimeWithTiebreaker(
                    userId, contactId, beforeTime, lastDisplayedId, pageable);
        } else {
            olderMessages = messageRepository.findConversationBeforeTime(
                    userId, contactId, beforeTime, pageable).getContent();
        }

        Map<Long, String> usernameCache = buildUsernameCache(olderMessages);

        Map<String, Object> response = new HashMap<>();
        response.put("content", olderMessages.stream()
                .map(msg -> convertToMap(msg, usernameCache)).collect(Collectors.toList()));
        response.put("hasMore", olderMessages.size() == size);

        return R.ok(response);
    }

    // 获取更新的消息（下拉刷新）
    @GetMapping("/history/newer")
    @EncryptedApi
    public R<?> getNewerMessages(
            @RequestHeader("X-Username") String username,
            @RequestParam Long contactId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime afterTime) {

        Long userId = getUserId(username);
        if (userId == null) return R.badRequest("用户不存在");

        List<PrivateMessage> messages = messageRepository.findConversationAfterTime(userId, contactId, afterTime);
        Map<Long, String> usernameCache = buildUsernameCache(messages);

        return R.ok(messages.stream()
                .map(msg -> convertToMap(msg, usernameCache)).collect(Collectors.toList()));
    }

    // 获取对话消息总数
    @GetMapping("/history/count")
    @EncryptedApi
    public R<?> getConversationCount(
            @RequestHeader("X-Username") String username,
            @RequestParam Long contactId) {

        Long userId = getUserId(username);
        if (userId == null) return R.badRequest("用户不存在");

        long count = messageRepository.countConversation(userId, contactId);
        return R.ok(Map.of("count", count));
    }

    // 获取未读消息计数（按联系人，返回 keyed by 用户名保持前端兼容）
    @GetMapping("/unread-counts")
    @EncryptedApi
    public R<?> getUnreadCounts(
            @RequestHeader("X-Username") String username) {

        Long userId = getUserId(username);
        if (userId == null) return R.badRequest("用户不存在");

        List<String> contacts = userContactRepository.findContactUsernamesByUsername(username);
        if (contacts.isEmpty()) {
            return R.ok(Collections.emptyMap());
        }

        // 批量查联系人 userId → username 映射
        Map<String, Long> contactUserIds = userRepository.findByUsernameIn(contacts)
                .stream().collect(Collectors.toMap(User::getUsername, User::getId));
        if (contactUserIds.isEmpty()) {
            return R.ok(Collections.emptyMap());
        }

        // 一次 GROUP BY 统计所有联系人的未读数，替代逐个联系人 COUNT 的 N+1 查询
        Map<Long, Long> unreadBySender = messageRepository.countUnreadBySenderIds(userId, contactUserIds.values())
                .stream().collect(Collectors.toMap(
                        row -> (Long) row[0],
                        row -> (Long) row[1],
                        Math::addExact));

        Map<String, Long> counts = new HashMap<>();
        for (String contact : contacts) {
            Long contactId = contactUserIds.get(contact);
            if (contactId != null) {
                counts.put(contact, unreadBySender.getOrDefault(contactId, 0L));
            }
        }
        return R.ok(counts);
    }

    // 标记与某个联系人的所有消息为已读（分批处理，每批30条）
    @PostMapping("/mark-all-as-read")
    @EncryptedApi
    public R<?> markAllAsRead(
            @RequestHeader("X-Username") String username,
            @RequestParam Long contactId) {

        Long userId = getUserId(username);
        if (userId == null) return R.badRequest("用户不存在");

        int batchSize = 30;
        int totalUpdated = 0;

        while (true) {
            Pageable pageable = PageRequest.of(0, batchSize);
            Page<Long> idPage = messageRepository.findUnreadMessageIdsByPage(
                    userId, contactId, pageable);

            List<Long> ids = idPage.getContent();
            if (ids.isEmpty()) break;

            totalUpdated += messageRepository.markAsReadByIds(ids);
            if (ids.size() < batchSize) break;
        }

        return R.ok(Map.of("updated", totalUpdated));
    }

    // ---- 辅助方法 ----

    private Long getUserId(String username) {
        return userRepository.findByUsername(username)
                .map(User::getId).orElse(null);
    }

    private Map<Long, String> buildUsernameCache(List<PrivateMessage> messages) {
        if (messages.isEmpty()) return Collections.emptyMap();
        Set<Long> userIds = new HashSet<>();
        for (PrivateMessage msg : messages) {
            userIds.add(msg.getSenderId());
            userIds.add(msg.getReceiverId());
        }
        return userRepository.findAllById(userIds)
                .stream().collect(Collectors.toMap(User::getId, User::getUsername));
    }

    private Map<String, Object> convertToMap(PrivateMessage msg, Map<Long, String> usernameCache) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", msg.getId());
        map.put("senderId", msg.getSenderId());
        map.put("receiverId", msg.getReceiverId());
        map.put("sender", usernameCache.getOrDefault(msg.getSenderId(), "未知用户"));
        map.put("receiver", usernameCache.getOrDefault(msg.getReceiverId(), "未知用户"));
        map.put("content", msg.getContent());
        map.put("tp", msg.getTp() != null ? msg.getTp() : "");
        map.put("sentTime", msg.getSentTime());
        map.put("isRead", msg.isRead());
        // 历史消息显示发送者当前 IP 属地（登录时记录在 Redis，无需改库）
        map.put("ipRegion", ipRegionService.getByUsername(usernameCache.get(msg.getSenderId())));
        return map;
    }
}
