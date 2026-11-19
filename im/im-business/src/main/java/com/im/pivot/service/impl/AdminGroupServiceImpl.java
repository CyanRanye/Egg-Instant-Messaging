package com.im.pivot.service.impl;

import com.im.common.result.PageResult;
import com.im.pivot.entity.*;
import com.im.pivot.handler.GlobalExceptionHandler.NotFoundException;
import com.im.pivot.repository.*;
import com.im.pivot.service.AdminGroupService;
import com.im.pivot.util.GroupBotIdentity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 管理端群聊管理服务：全平台群分页、详情、消息查看/删除、强制解散。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminGroupServiceImpl implements AdminGroupService {
    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final GroupAiBotRepository groupAiBotRepository;
    private final GroupJoinRequestRepository joinRequestRepository;
    private final ChatGroupMessageRepository messageRepository;
    private final UserRepository userRepository;

    /** 管理端每页最大条数 */
    private static final int MAX_PAGE_SIZE = 100;
    /** 分批删除消息：每批 500 条 */
    private static final int DELETE_BATCH_SIZE = 500;

    @Override
    public PageResult<Map<String, Object>> listGroupsForAdmin(String operator, int page, int size, String keyword) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        String safeKeyword = keyword == null || keyword.trim().isEmpty() ? null : keyword.trim();

        PageRequest pageable = PageRequest.of(safePage - 1, safeSize, Sort.by(Sort.Direction.DESC, "id"));
        Page<Group> groupPage = groupRepository.findAllForAdmin(safeKeyword, pageable);

        List<Group> groups = groupPage.getContent();
        // 批量判定这批群是否开启了小悠机器人，避免逐群查 ql_ai_bot
        Set<Long> botGroupIds = groups.isEmpty() ? Collections.emptySet()
                : groupAiBotRepository.findByGroupIdInAndRoleCode(
                        groups.stream().map(Group::getId).collect(Collectors.toList()),
                        AiRole.ROLE_CODE_XIAOYOU)
                    .stream()
                    .filter(GroupAiBot::isEnabled)
                    .map(GroupAiBot::getGroupId)
                    .collect(Collectors.toSet());

        List<Map<String, Object>> records = groups.stream()
                .map(g -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("id", g.getId());
                    m.put("name", g.getName());
                    m.put("owner", g.getOwner());
                    m.put("totalMembers", g.getTotalMembers());
                    m.put("description", g.getDescription());
                    m.put("avatar", g.getAvatar());
                    m.put("createdAt", g.getCreatedAt() != null ? g.getCreatedAt().toString() : null);
                    m.put("botEnabled", botGroupIds.contains(g.getId()));
                    return m;
                })
                .collect(Collectors.toList());

        return new PageResult<>(records, groupPage.getTotalElements(), safePage, safeSize, groupPage.getTotalPages());
    }

    @Override
    public Map<String, Object> getGroupDetailForAdmin(String operator, Long groupId) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new NotFoundException("群聊不存在"));

        Map<String, Object> m = new HashMap<>();
        m.put("id", group.getId());
        m.put("name", group.getName());
        m.put("owner", group.getOwner());
        m.put("totalMembers", group.getTotalMembers());
        m.put("description", group.getDescription());
        m.put("avatar", group.getAvatar());
        m.put("createdAt", group.getCreatedAt() != null ? group.getCreatedAt().toString() : null);

        boolean botEnabled = groupAiBotRepository.findByGroupIdAndRoleCode(groupId, AiRole.ROLE_CODE_XIAOYOU)
                .map(GroupAiBot::isEnabled)
                .orElse(false);
        m.put("botEnabled", botEnabled);
        // 群里实际成员行数（与 totalMembers 对照，便于管理员核对）
        m.put("memberCount", groupMemberRepository.findByGroupId(groupId).size());
        // 消息总数
        m.put("messageCount", messageRepository.countConversation(groupId));
        return m;
    }

    @Override
    public PageResult<Map<String, Object>> listGroupMessagesForAdmin(String operator, Long groupId, int page, int size) {
        if (!groupRepository.existsById(groupId)) {
            throw new NotFoundException("群聊不存在");
        }
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        PageRequest pageable = PageRequest.of(safePage - 1, safeSize, Sort.by(Sort.Direction.DESC, "id"));
        Page<ChatGroupMessage> msgPage = messageRepository.findByGroupIdForAdmin(groupId, pageable);

        List<ChatGroupMessage> messages = msgPage.getContent();
        // 批量映射发送者，避免 N+1
        Map<Long, User> userCache = messages.isEmpty() ? Collections.emptyMap()
                : userRepository.findAllById(messages.stream()
                        .map(ChatGroupMessage::getSenderId)
                        .collect(Collectors.toSet()))
                    .stream().collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));

        List<Map<String, Object>> records = messages.stream()
                .map(msg -> {
                    Map<String, Object> m = new HashMap<>();
                    boolean bot = GroupBotIdentity.isBot(msg.getSenderId());
                    User sender = bot ? null : userCache.get(msg.getSenderId());
                    m.put("id", msg.getId());
                    m.put("senderId", msg.getSenderId());
                    m.put("sender", bot ? GroupBotIdentity.SENDER_NAME
                            : (sender != null ? sender.getUsername() : "未知用户"));
                    m.put("senderNickname", bot ? GroupBotIdentity.NICKNAME
                            : (sender != null ? sender.getDisplayName() : "未知用户"));
                    m.put("msgType", msg.resolveMsgType());
                    m.put("content", msg.getContent());
                    m.put("imagePath", msg.getImagePath());
                    m.put("voiceDuration", msg.getVoiceDuration() != null ? msg.getVoiceDuration() : 0);
                    m.put("sentTime", msg.getSentTime() != null ? msg.getSentTime().toString() : null);
                    return m;
                })
                .collect(Collectors.toList());

        return new PageResult<>(records, msgPage.getTotalElements(), safePage, safeSize, msgPage.getTotalPages());
    }

    @Override
    @Transactional
    public void deleteGroupMessageForAdmin(String operator, Long groupId, Long messageId) {
        int deleted = messageRepository.deleteByIdAndGroupId(messageId, groupId);
        if (deleted == 0) {
            throw new NotFoundException("消息不存在或不属于该群");
        }
        log.info("[群聊管理] 管理员 {} 删除群 {} 的消息 {}", operator, groupId, messageId);
    }

    @Override
    @Transactional
    public long clearGroupMessagesForAdmin(String operator, Long groupId) {
        if (!groupRepository.existsById(groupId)) {
            throw new NotFoundException("群聊不存在");
        }
        long total = deleteMessagesInBatches(groupId);
        log.info("[群聊管理] 管理员 {} 清空群 {} 消息，共 {} 条", operator, groupId, total);
        return total;
    }

    @Override
    @Transactional
    public Map<String, Object> disbandGroupForAdmin(String operator, Long groupId, boolean keepMessages) {
        Group group = groupRepository.findByIdForUpdate(groupId)
                .orElseThrow(() -> new NotFoundException("群聊不存在"));

        long deletedMessages = 0;
        if (!keepMessages) {
            // 不保留消息：分批删除，每批 500 条，循环到删完为止
            deletedMessages = deleteMessagesInBatches(groupId);
        }

        // 删除成员关系、群主关系（群行本身）、入群申请、机器人绑定
        groupMemberRepository.deleteByGroupId(groupId);
        joinRequestRepository.deleteByGroupId(groupId);
        groupAiBotRepository.deleteByGroupId(groupId);
        groupRepository.delete(group);

        log.info("[群聊管理] 管理员 {} 强制解散群 {}（{}），共删除消息 {} 条",
                operator, groupId, keepMessages ? "保留消息" : "不保留消息", deletedMessages);

        Map<String, Object> result = new HashMap<>();
        result.put("message", "群聊已解散");
        result.put("deletedMessages", deletedMessages);
        return result;
    }

    /**
     * 分批删除某群消息：每批 500 条，直到某批返回 0。
     * 用 DELETE ... LIMIT 控制单条 SQL 的影响行数，避免一次性删除海量行导致长时间锁表，
     * 调用方（解散 / 清空）在外层事务里循环执行。
     */
    private long deleteMessagesInBatches(Long groupId) {
        long total = 0;
        while (true) {
            int batch = messageRepository.deleteBatchByGroupId(groupId, DELETE_BATCH_SIZE);
            total += batch;
            if (batch < DELETE_BATCH_SIZE) {
                break;
            }
        }
        return total;
    }
}
