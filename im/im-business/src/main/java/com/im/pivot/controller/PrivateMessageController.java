package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.pivot.repository.PrivateMessageRepository;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.entity.PrivateMessage;
import com.im.pivot.entity.User;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.UnreadCountService;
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
    private final UnreadCountService unreadCountService;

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
        Map<Long, User> userCache = buildUserCache(messagePage.getContent());

        Map<String, Object> response = new HashMap<>();
        response.put("content", messagePage.getContent().stream()
                .map(msg -> convertToMap(msg, userCache)).collect(Collectors.toList()));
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

        Map<Long, User> userCache = buildUserCache(olderMessages);

        Map<String, Object> response = new HashMap<>();
        response.put("content", olderMessages.stream()
                .map(msg -> convertToMap(msg, userCache)).collect(Collectors.toList()));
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
        Map<Long, User> userCache = buildUserCache(messages);

        return R.ok(messages.stream()
                .map(msg -> convertToMap(msg, userCache)).collect(Collectors.toList()));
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

    // 获取未读消息计数（按联系人，返回 keyed by 用户名，前端直接使用）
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

        // 从 Redis 批量读取各联系人未读数，miss 时回源 DB 批量统计
        Map<Long, Long> unreadBySender = unreadCountService.getConversations(userId, new java.util.ArrayList<>(contactUserIds.values()));

        Map<String, Long> counts = new HashMap<>();
        for (String contact : contacts) {
            Long contactId = contactUserIds.get(contact);
            if (contactId != null) {
                counts.put(contact, unreadBySender.getOrDefault(contactId, 0L));
            }
        }
        return R.ok(counts);
    }

    // 标记与某个联系人的会话未读清零：小表改一行 + 清 Redis 缓存，
    // 避免按 30 条一批回写主表（1 万条未读要 300+ 个事务）
    @PostMapping("/mark-all-as-read")
    @EncryptedApi
    public R<?> markAllAsRead(
            @RequestHeader("X-Username") String username,
            @RequestParam Long contactId) {

        Long userId = getUserId(username);
        if (userId == null) return R.badRequest("用户不存在");

        long cleared = unreadCountService.getConversation(userId, contactId);
        unreadCountService.clearConversation(userId, contactId);

        return R.ok(Map.of("updated", cleared));
    }

    /**
     * 会话摘要批量接口：每个联系人返回最后一条消息
     * 会话列表的 lastMessage 预览由此填充
     * 客户端在加载联系人时主动拉取
     */
    @GetMapping("/conversation-summaries")
    @EncryptedApi
    public R<?> conversationSummaries(@RequestHeader("X-Username") String username) {
        Long userId = getUserId(username);
        if (userId == null) return R.badRequest("用户不存在");

        Map<String, Map<String, Object>> summaries = new HashMap<>();
        for (Object[] row : messageRepository.findLatestPerConversation(userId)) {
            Map<String, Object> item = new HashMap<>();
            String tp = row[3] != null ? String.valueOf(row[3]) : "";
            item.put("content", row[2] != null ? row[2] : "");
            item.put("tp", tp);
            // 存量行 msg_type 恒为 1，这里同样按 tp 兜底，保证会话列表 "[语音]"/"[图片]" 预览正确
            Integer storedType = row[5] != null ? ((Number) row[5]).intValue() : null;
            int msgType = (storedType != null && storedType != PrivateMessage.TYPE_TEXT)
                    ? storedType
                    : (tp.isEmpty() ? PrivateMessage.TYPE_TEXT
                        : (PrivateMessage.isVoicePath(tp) ? PrivateMessage.TYPE_VOICE : PrivateMessage.TYPE_IMAGE));
            item.put("msgType", msgType);
            item.put("time", row[4] != null ? row[4].toString() : "");
            item.put("mine", userId.equals(((Number) row[1]).longValue()));
            summaries.put(String.valueOf(row[0]), item);
        }
        return R.ok(summaries);
    }

    // 一键已读：当前用户所有会话的未读清零
    @PostMapping("/mark-all-read")
    @EncryptedApi
    public R<?> markAllRead(@RequestHeader("X-Username") String username) {
        Long userId = getUserId(username);
        if (userId == null) return R.badRequest("用户不存在");

        long cleared = unreadCountService.getTotal(userId);
        unreadCountService.clearAll(userId);

        return R.ok(Map.of("updated", cleared));
    }

    // ---- 辅助方法 ----

    private Long getUserId(String username) {
        return userRepository.findByUsername(username)
                .map(User::getId).orElse(null);
    }

    private Map<Long, User> buildUserCache(List<PrivateMessage> messages) {
        if (messages.isEmpty()) return Collections.emptyMap();
        Set<Long> userIds = new HashSet<>();
        for (PrivateMessage msg : messages) {
            userIds.add(msg.getSenderId());
            userIds.add(msg.getReceiverId());
        }
        return userRepository.findAllById(userIds)
                .stream().collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));
    }

    private Map<String, Object> convertToMap(PrivateMessage msg, Map<Long, User> userCache) {
        Map<String, Object> map = new HashMap<>();
        User sender = userCache.get(msg.getSenderId());
        User receiver = userCache.get(msg.getReceiverId());
        String senderUsername = sender != null ? sender.getUsername() : "未知用户";
        map.put("id", String.valueOf(msg.getId()));
        map.put("senderId", msg.getSenderId());
        map.put("receiverId", msg.getReceiverId());
        map.put("sender", senderUsername);
        map.put("receiver", receiver != null ? receiver.getUsername() : "未知用户");
        // 展示用昵称；账户号字段保持不变，前端仍用它定位会话
        map.put("senderNickname", sender != null ? sender.getDisplayName() : "未知用户");
        map.put("receiverNickname", receiver != null ? receiver.getDisplayName() : "未知用户");
        map.put("content", msg.getContent());
        map.put("tp", msg.getTp() != null ? msg.getTp() : "");
        // 存量图片行没有 msg_type，按 tp 兜底，前端只认这个字段
        map.put("msgType", msg.resolveMsgType());
        map.put("voiceDuration", msg.getVoiceDuration() != null ? msg.getVoiceDuration() : 0);
        map.put("sentTime", msg.getSentTime());
        // 历史消息显示发送者当前 IP 属地
        map.put("ipRegion", sender != null ? ipRegionService.getByUsername(senderUsername) : null);
        return map;
    }
}
