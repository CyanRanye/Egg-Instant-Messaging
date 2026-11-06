package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.pivot.entity.PrivateMessage;
import com.im.pivot.entity.User;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.repository.PrivateMessageRepository;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 私聊消息查询服务：历史消息、未读计数、会话摘要。
 *
 * <p>与 {@link PrivateMessageService}（负责落库/撤回）区分：这里只读，不写主表。</p>
 */
@Service
@RequiredArgsConstructor
public class PrivateMessageQueryServiceImpl implements PrivateMessageQueryService {
    private final PrivateMessageRepository messageRepository;
    private final UserContactRepository userContactRepository;
    private final UserRepository userRepository;
    private final IpRegionService ipRegionService;
    private final UnreadCountService unreadCountService;

    /** 获取与指定联系人的聊天历史（分页）。 */
    @Override
    public Map<String, Object> getChatHistory(String username, Long contactId, int page, int size) {
        Long userId = getUserId(username);
        if (userId == null) throw new BusinessException("用户不存在");

        size = Math.min(size, 50);
        Pageable pageable = PageRequest.of(page, size);

        Page<PrivateMessage> messagePage = messageRepository.findConversationByPage(userId, contactId, pageable);
        Map<Long, User> userCache = buildUserCache(messagePage.getContent());
        Map<String, String> regionCache = buildRegionCache(userCache);

        Map<String, Object> response = new HashMap<>();
        response.put("content", messagePage.getContent().stream()
                .map(msg -> convertToMap(msg, userCache, regionCache)).collect(Collectors.toList()));
        response.put("totalElements", messagePage.getTotalElements());
        response.put("totalPages", messagePage.getTotalPages());
        response.put("currentPage", messagePage.getNumber());
        response.put("pageSize", messagePage.getSize());
        response.put("hasNext", messagePage.hasNext());
        response.put("hasPrevious", messagePage.hasPrevious());

        return response;
    }

    /** 获取更早的历史消息（上拉加载）。 */
    @Override
    public Map<String, Object> getOlderMessages(String username, Long contactId, LocalDateTime beforeTime,
                                 Long lastDisplayedId, int size) {
        Long userId = getUserId(username);
        if (userId == null) throw new BusinessException("用户不存在");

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
        Map<String, String> regionCache = buildRegionCache(userCache);

        Map<String, Object> response = new HashMap<>();
        response.put("content", olderMessages.stream()
                .map(msg -> convertToMap(msg, userCache, regionCache)).collect(Collectors.toList()));
        response.put("hasMore", olderMessages.size() == size);

        return response;
    }

    /** 获取增量消息（下拉刷新）。 */
    @Override
    public List<Map<String, Object>> getNewerMessages(String username, Long contactId, LocalDateTime afterTime) {
        Long userId = getUserId(username);
        if (userId == null) throw new BusinessException("用户不存在");

        List<PrivateMessage> messages = messageRepository.findConversationAfterTime(userId, contactId, afterTime);
        Map<Long, User> userCache = buildUserCache(messages);
        Map<String, String> regionCache = buildRegionCache(userCache);

        return messages.stream()
                .map(msg -> convertToMap(msg, userCache, regionCache)).collect(Collectors.toList());
    }

    /** 获取对话消息总数。 */
    @Override
    public Map<String, Object> getConversationCount(String username, Long contactId) {
        Long userId = getUserId(username);
        if (userId == null) throw new BusinessException("用户不存在");

        long count = messageRepository.countConversation(userId, contactId);
        return Map.of("count", count);
    }

    /** 获取未读消息计数（按联系人，返回 keyed by 用户名，前端直接使用）。 */
    @Override
    public Map<String, Long> getUnreadCounts(String username) {
        Long userId = getUserId(username);
        if (userId == null) throw new BusinessException("用户不存在");

        List<String> contacts = userContactRepository.findContactUsernamesByUsername(username);
        if (contacts.isEmpty()) {
            return Collections.emptyMap();
        }

        /**
         * 批量查联系人 userId → username 映射
         */
        Map<String, Long> contactUserIds = userRepository.findByUsernameIn(contacts)
                .stream().collect(Collectors.toMap(User::getUsername, User::getId));
        if (contactUserIds.isEmpty()) {
            return Collections.emptyMap();
        }

        /**
         * 从 conversation_unread 小表一次 IN 查询读出各联系人未读数（无 Redis 缓存层）
         */
        Map<Long, Long> unreadBySender = unreadCountService.getConversations(
                userId, new ArrayList<>(contactUserIds.values()));

        Map<String, Long> counts = new HashMap<>();
        for (String contact : contacts) {
            Long contactId = contactUserIds.get(contact);
            if (contactId != null) {
                counts.put(contact, unreadBySender.getOrDefault(contactId, 0L));
            }
        }
        return counts;
    }

    /** 标记与某个联系人的会话未读清零：只改 conversation_unread 一行，没有 Redis 缓存需要清理。 */
    @Override
    public Map<String, Object> markAllAsRead(String username, Long contactId) {
        Long userId = getUserId(username);
        if (userId == null) throw new BusinessException("用户不存在");

        long cleared = unreadCountService.getConversation(userId, contactId);
        unreadCountService.clearConversation(userId, contactId);

        return Map.of("updated", cleared);
    }

    /** 会话摘要批量接口：每个联系人返回最后一条消息。 */
    @Override
    public Map<String, Map<String, Object>> conversationSummaries(String username) {
        Long userId = getUserId(username);
        if (userId == null) throw new BusinessException("用户不存在");

        Map<String, Map<String, Object>> summaries = new HashMap<>();
        for (Object[] row : messageRepository.findLatestPerConversation(userId)) {
            Map<String, Object> item = new HashMap<>();
            String tp = row[3] != null ? String.valueOf(row[3]) : "";
            item.put("content", row[2] != null ? row[2] : "");
            item.put("tp", tp);
            /**
             * 存量行 msg_type 恒为 1，这里同样按 tp 兜底，保证会话列表 "[语音]"/"[图片]"/"[视频]" 预览正确
             */
            Integer storedType = row[5] != null ? ((Number) row[5]).intValue() : null;
            int msgType;
            if (storedType != null && storedType != PrivateMessage.TYPE_TEXT) {
                msgType = storedType;
            } else if (tp.isEmpty()) {
                msgType = PrivateMessage.TYPE_TEXT;
            } else if (PrivateMessage.isVoicePath(tp)) {
                msgType = PrivateMessage.TYPE_VOICE;
            } else {
                msgType = PrivateMessage.isVideoPath(tp)
                        ? PrivateMessage.TYPE_VIDEO : PrivateMessage.TYPE_IMAGE;
            }
            item.put("msgType", msgType);
            item.put("time", row[4] != null ? row[4].toString() : "");
            item.put("mine", userId.equals(((Number) row[1]).longValue()));
            summaries.put(String.valueOf(row[0]), item);
        }
        return summaries;
    }

    /** 一键已读：当前用户所有会话的未读清零。 */
    @Override
    public Map<String, Object> markAllRead(String username) {
        Long userId = getUserId(username);
        if (userId == null) throw new BusinessException("用户不存在");

        long cleared = unreadCountService.getTotal(userId);
        unreadCountService.clearAll(userId);

        return Map.of("updated", cleared);
    }

    /**
     * ---- 辅助方法 ----
     */

    private Long getUserId(String username) {
        return userRepository.findByUsername(username)
                .map(User::getId).orElse(null);
    }

    /**
     * 批量查询消息涉及的用户
     */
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

    /**
     * 批量取本页发送者的 IP 属地：一次 MGET
     * 将「每条消息一次 GET」降为「每页一次 MGET」
     */
    private Map<String, String> buildRegionCache(Map<Long, User> userCache) {
        if (userCache.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<String> senders = userCache.values().stream()
                .map(User::getUsername)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return ipRegionService.batchGetByUsernames(senders);
    }

    /**
     * 消息实体转前端视图 Map
     */
    private Map<String, Object> convertToMap(PrivateMessage msg, Map<Long, User> userCache,
                                             Map<String, String> regionCache) {
        Map<String, Object> map = new HashMap<>();
        User sender = userCache.get(msg.getSenderId());
        User receiver = userCache.get(msg.getReceiverId());
        String senderUsername = sender != null ? sender.getUsername() : "未知用户";
        map.put("id", String.valueOf(msg.getId()));
        map.put("senderId", msg.getSenderId());
        map.put("receiverId", msg.getReceiverId());
        map.put("sender", senderUsername);
        map.put("receiver", receiver != null ? receiver.getUsername() : "未知用户");
        /**
         * 展示用昵称；账户号字段保持不变，前端仍用它定位会话
         */
        map.put("senderNickname", sender != null ? sender.getDisplayName() : "未知用户");
        map.put("receiverNickname", receiver != null ? receiver.getDisplayName() : "未知用户");
        map.put("content", msg.getContent());
        map.put("tp", msg.getTp() != null ? msg.getTp() : "");
        /**
         * 存量图片行没有 msg_type，按 tp 兜底，前端只认这个字段
         */
        map.put("msgType", msg.resolveMsgType());
        map.put("voiceDuration", msg.getVoiceDuration() != null ? msg.getVoiceDuration() : 0);
        map.put("sentTime", msg.getSentTime());
        /**
         * 历史消息显示发送者当前 IP 属地（本页一次批量取回）
         */
        map.put("ipRegion", sender != null ? regionCache.get(senderUsername) : null);
        return map;
    }
}
