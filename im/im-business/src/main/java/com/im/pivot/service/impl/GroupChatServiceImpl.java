package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.common.result.PageResult;
import com.im.pivot.entity.ChatGroupMessage;
import com.im.pivot.entity.Group;
import com.im.pivot.entity.User;
import com.im.pivot.handler.GlobalExceptionHandler.ForbiddenException;
import com.im.pivot.repository.ChatGroupMessageRepository;
import com.im.pivot.repository.GroupMemberRepository;
import com.im.pivot.repository.GroupRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.util.GroupBotIdentity;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 群聊消息查询服务：会话摘要、历史消息（分页 / 上拉 / 下拉）与总数。
 */
@Service
@RequiredArgsConstructor
public class GroupChatServiceImpl implements GroupChatService {
    private final ChatGroupMessageRepository messageRepository;
    private final GroupRepository groupRepository;
    private final UserRepository userRepository;
    private final IpRegionService ipRegionService;
    private final GroupMemberRepository groupMemberRepository;

    /** 获取用户群聊列表摘要（分页）。 */
    @Override
    public PageResult<Map<String, Object>> getGroupChatSummary(String username, int page, int size, String keyword) {
        page = Math.max(page, 1);
        size = Math.min(Math.max(size, 1), 50);
        String safeKeyword = keyword == null ? null : keyword.trim();
        if (safeKeyword != null && safeKeyword.isEmpty()) safeKeyword = null;

        /**
         * 按群 id 升序，保证多页顺序稳定，不会因为数据库返回顺序不定导致重复或漏群
         */
        PageRequest pageable = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.ASC, "id"));

        Page<Group> groupPage = safeKeyword == null
                ? groupRepository.findByMemberUsername(username, pageable)
                : groupRepository.findByMemberUsernameAndNameKeyword(username, safeKeyword, pageable);

        List<Group> groups = groupPage.getContent();

        /**
         * 一次 SQL 批量取这批群的最新一条消息（窗口函数按群分组取最新行），同时收集 senderId
         */
        Set<Long> allSenderIds = new HashSet<>();
        Map<Long, ChatGroupMessage> groupLatestMap = new HashMap<>();

        if (!groups.isEmpty()) {
            List<Long> groupIds = groups.stream().map(Group::getId).collect(Collectors.toList());
            for (ChatGroupMessage latest : messageRepository.findLatestByGroupIds(groupIds)) {
                groupLatestMap.put(latest.getGroupId(), latest);
                allSenderIds.add(latest.getSenderId());
            }
        }

        /**
         * 批量查询所有涉及的用户名与昵称（昵称仅用于展示，账户号仍是消息归属依据）
         */
        Map<Long, User> userCache = userRepository.findAllById(allSenderIds)
                .stream().collect(Collectors.toMap(User::getId, u -> u));
        Map<Long, String> usernameCache = userCache.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().getUsername()));

        List<Map<String, Object>> records = groups.stream().map(group -> {
            Map<String, Object> groupInfo = new HashMap<>();
            groupInfo.put("groupId", group.getId());
            groupInfo.put("groupName", group.getName());
            groupInfo.put("totalMembers", group.getTotalMembers());
            /**
             * 群头像（对象存储相对路径，前端拼 /uploads/）；未设置时前端回退为群名首字
             */
            groupInfo.put("avatar", group.getAvatar());
            /**
             * 群介绍（ql 表原有的 description 字段）
             */
            groupInfo.put("description", group.getDescription());

            ChatGroupMessage latest = groupLatestMap.get(group.getId());
            if (latest != null) {
                /**
                 * 媒体消息没有文本内容，用 [图片]/[语音]/[视频] 占位，
                 * 否则群列表第二行会是一片空白
                 */
                groupInfo.put("lastMessage", latest.getPreviewText());
                groupInfo.put("lastMsgType", latest.resolveMsgType());
                groupInfo.put("lastMessageTime", latest.getSentTime());
                /**
                 * 小悠用保留 senderId=0 落库，查用户表必然查不到，
                 * 这里必须走身份工具判断，否则群列表第二行会变成「未知用户：…」
                 */
                if (GroupBotIdentity.isBot(latest.getSenderId())) {
                    groupInfo.put("lastSender", GroupBotIdentity.SENDER_NAME);
                    groupInfo.put("lastSenderNickname", GroupBotIdentity.NICKNAME);
                    groupInfo.put("lastSenderType", GroupBotIdentity.SENDER_TYPE_BOT);
                } else {
                    groupInfo.put("lastSender", usernameCache.getOrDefault(latest.getSenderId(), "未知用户"));
                    User lastSender = userCache.get(latest.getSenderId());
                    groupInfo.put("lastSenderNickname", lastSender != null ? lastSender.getDisplayName() : "未知用户");
                    groupInfo.put("lastSenderType", GroupBotIdentity.SENDER_TYPE_USER);
                }
            } else {
                groupInfo.put("lastMessage", "暂无消息");
                groupInfo.put("lastMessageTime", group.getCreatedAt());
                groupInfo.put("lastSender", "");
            }

            groupInfo.put("hasNewMessage", false);

            return groupInfo;
        }).collect(Collectors.toList());

        return new PageResult<>(records, groupPage.getTotalElements(), page, size, groupPage.getTotalPages());
    }

    /** 分页获取群聊历史消息（最新的在前）。 */
    @Override
    public Map<String, Object> getGroupChatHistory(String username, Long groupId, int page, int size) {
        /**
         * 验证用户是否是该群成员
         */
        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent() || !groupMemberRepository.existsByGroupIdAndUsername(groupId, username)) {
            throw new ForbiddenException("无权访问该群聊历史消息");
        }
        String groupName = groupOpt.get().getName();

        size = Math.min(size, 50);
        Pageable pageable = PageRequest.of(page, size);
        Page<ChatGroupMessage> messagePage = messageRepository.findConversationByPage(groupId, pageable);

        List<ChatGroupMessage> messages = messagePage.getContent();
        Map<Long, User> userCache = buildUserCache(messages);
        Map<String, String> regionCache = buildRegionCache(userCache);

        List<Map<String, Object>> content = messages.stream()
                .map(msg -> convertToMap(msg, userCache, regionCache, groupName))
                .collect(Collectors.toList());

        Map<String, Object> response = new HashMap<>();
        response.put("content", content);
        response.put("totalElements", messagePage.getTotalElements());
        response.put("totalPages", messagePage.getTotalPages());
        response.put("currentPage", messagePage.getNumber());
        response.put("pageSize", messagePage.getSize());
        response.put("hasNext", messagePage.hasNext());
        response.put("hasPrevious", messagePage.hasPrevious());

        return response;
    }

    /** 获取更早的消息记录（上拉加载）。 */
    @Override
    public Map<String, Object> getOlderMessages(String username, Long groupId, LocalDateTime beforeTime,
                                                  Long lastDisplayedId, int size) {
        /**
         * 验证用户是否是该群成员
         */
        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent() || !groupMemberRepository.existsByGroupIdAndUsername(groupId, username)) {
            throw new ForbiddenException("无权访问");
        }
        String groupName = groupOpt.get().getName();

        size = Math.min(size, 50);
        Pageable pageable = PageRequest.of(0, size);

        List<ChatGroupMessage> olderMessages;
        if (lastDisplayedId != null) {
            olderMessages = messageRepository.findConversationBeforeTimeWithTiebreaker(
                    groupId, beforeTime, lastDisplayedId, pageable);
        } else {
            olderMessages = messageRepository.findConversationBeforeTime(
                    groupId, beforeTime, pageable).getContent();
        }

        Map<Long, User> userCache = buildUserCache(olderMessages);
        Map<String, String> regionCache = buildRegionCache(userCache);

        Map<String, Object> response = new HashMap<>();
        response.put("content", olderMessages.stream()
                .map(msg -> convertToMap(msg, userCache, regionCache, groupName)).collect(Collectors.toList()));
        response.put("hasMore", olderMessages.size() == size);

        return response;
    }

    /** 获取增量消息（下拉刷新）。 */
    @Override
    public Map<String, Object> getNewerMessages(String username, Long groupId, LocalDateTime afterTime) {
        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent() || !groupMemberRepository.existsByGroupIdAndUsername(groupId, username)) {
            throw new ForbiddenException("无权访问");
        }
        String groupName = groupOpt.get().getName();

        List<ChatGroupMessage> messages = messageRepository.findConversationAfterTime(groupId, afterTime);

        Map<Long, User> userCache = buildUserCache(messages);
        Map<String, String> regionCache = buildRegionCache(userCache);

        Map<String, Object> response = new HashMap<>();
        response.put("content", messages.stream()
                .map(msg -> convertToMap(msg, userCache, regionCache, groupName)).collect(Collectors.toList()));
        response.put("hasMore", false);

        return response;
    }

    /** 获取群聊消息总数。 */
    @Override
    public Map<String, Object> getCount(String username, Long groupId) {
        Optional<Group> groupOpt = groupRepository.findById(groupId);
        if (!groupOpt.isPresent() || !groupMemberRepository.existsByGroupIdAndUsername(groupId, username)) {
            throw new ForbiddenException("无权访问");
        }

        long count = messageRepository.countConversation(groupId);
        return Collections.singletonMap("count", count);
    }

    /**
     * ---- 批量查询辅助方法 ----
     */

    /**
     * 从消息列表中收集所有唯一的 senderId，批量查询用户
     * 将 N 次单查降为 1 次 IN 查询；同一份缓存同时提供账户号与昵称
     */
    private Map<Long, User> buildUserCache(List<ChatGroupMessage> messages) {
        if (messages.isEmpty()) return Collections.emptyMap();
        Set<Long> senderIds = messages.stream()
                .map(ChatGroupMessage::getSenderId)
                .collect(Collectors.toSet());
        return userRepository.findAllById(senderIds)
                .stream().collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));
    }

    /**
     * 批量取本页发送者的 IP 属地：一次 MGET
     * 将「每条消息一次 GET」降为「每页一次 MGET」，且同一发送者只查一次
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
     * 消息实体转Map（带用户缓存，避免N+1）
     */
    private Map<String, Object> convertToMap(ChatGroupMessage msg, Map<Long, User> userCache,
                                             Map<String, String> regionCache, String groupName) {
        Map<String, Object> map = new HashMap<>();
        boolean bot = GroupBotIdentity.isBot(msg.getSenderId());
        User sender = bot ? null : userCache.get(msg.getSenderId());
        String senderUsername = bot ? GroupBotIdentity.SENDER_NAME
                : (sender != null ? sender.getUsername() : "未知用户");
        map.put("id", msg.getId());
        map.put("senderId", msg.getSenderId());
        map.put("groupId", msg.getGroupId());
        map.put("sender", senderUsername);
        /**
         * 展示用昵称：账户号仍是前端投递/去重的依据
         */
        map.put("senderNickname", bot ? GroupBotIdentity.NICKNAME
                : (sender != null ? sender.getDisplayName() : "未知用户"));
        /**
         * 发送者类型供前端渲染机器人气泡；不靠 sender 字符串判断，
         * 这样即使真有用户占用 xiaoyou 这个名字也不会被误认为小悠
         */
        map.put("senderType", GroupBotIdentity.senderTypeOf(msg.getSenderId()));
        map.put("groupName", groupName);
        map.put("content", msg.getContent());
        map.put("imagePath", msg.getImagePath());
        /**
         * 存量图片行没有 msg_type，按 image_path 兜底，前端只认这个字段
         */
        map.put("msgType", msg.resolveMsgType());
        map.put("voiceDuration", msg.getVoiceDuration() != null ? msg.getVoiceDuration() : 0);
        map.put("sentTime", msg.getSentTime().toString());
        /**
         * 历史消息显示发送者当前 IP 属地（登录时记录在 Redis，本页一次批量取回）
         */
        map.put("ipRegion", sender != null ? regionCache.get(senderUsername) : null);
        return map;
    }
}
