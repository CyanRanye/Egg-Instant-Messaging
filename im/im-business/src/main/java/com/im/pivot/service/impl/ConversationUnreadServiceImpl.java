package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.pivot.entity.ConversationUnread;
import com.im.pivot.entity.User;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.repository.ConversationUnreadRepository;
import com.im.pivot.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 私聊会话未读计数服务（表 {@code conversation_unread}）。
 *
 * <p>未读数若存在 {@code private_messages.is_read} 上，意味着：</p>
 * <ul>
 *   <li>每条消息插入都要多维护一棵二级索引（receiver_id, is_read）；</li>
 *   <li>统计未读要 COUNT(*) 扫消息表；</li>
 *   <li>打开会话清未读要把未读行逐批 UPDATE 回主表（1 万条未读 = 300+ 个事务）。</li>
 * </ul>
 *
 * <p>未读按「会话一行」存放，行数等于会话数而不是消息数：
 * 新消息一次累加，清未读改一行，总未读一次 SUM。</p>
 *
 * <p>这张小表是未读计数的<b>唯一事实源</b>：上层的 {@link UnreadCountService} 不再维护
 * Redis 计数缓存，所有读写都直接落在本表，避免双源不一致导致的红点脏值。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConversationUnreadServiceImpl implements ConversationUnreadService {

    private final ConversationUnreadRepository repository;
    private final UserRepository userRepository;
    private final JdbcTemplate jdbcTemplate;

    /**
     * 未读累加的原生 UPSERT。
     *
     * <p>走 {@link JdbcTemplate#batchUpdate} 而不是逐条调 repository：配合
     * {@code rewriteBatchedStatements=true}，整批 N 个会话被合并成一条 SQL 下发，
     * 往返次数与会话数无关。</p>
     */
    private static final String INCREASE_SQL = """
            INSERT INTO conversation_unread (receiver_id, sender_id, unread_count)
            VALUES (?, ?, ?)
            ON DUPLICATE KEY UPDATE unread_count = unread_count + VALUES(unread_count)
            """;

    /** 当前用户还有未读的会话列表，按未读数降序。 */
    @Override
    public List<Map<String, Object>> listByUsername(String username) {
        Long userId = resolveUserId(username);
        if (userId == null) {
            throw new BusinessException("用户不存在");
        }
        return listUnreadConversations(userId);
    }

    /** 当前用户总未读。 */
    @Override
    public long totalByUsername(String username) {
        Long userId = resolveUserId(username);
        if (userId == null) {
            throw new BusinessException("用户不存在");
        }
        return totalOf(userId);
    }

    /**
     * 按账户号解析用户 ID
     */
    private Long resolveUserId(String username) {
        return userRepository.findByUsername(username).map(User::getId).orElse(null);
    }

    /** 批量累加未读。同一批里同一会话只会有一条 Delta（调用方已聚合）。 */
    @Transactional
    @Override
    public void incrementBatch(List<Delta> deltas) {
        if (deltas == null || deltas.isEmpty()) {
            return;
        }
        List<Delta> valid = new ArrayList<>(deltas.size());
        for (Delta delta : deltas) {
            if (delta.receiverId() == null || delta.senderId() == null || delta.count() <= 0) {
                continue;
            }
            valid.add(delta);
        }
        if (valid.isEmpty()) {
            return;
        }
        // 按 (receiver_id, sender_id) 主键升序整批写入：并发消费批次对重叠会话行的
        // 加锁顺序全局一致，消除 INSERT ... ON DUPLICATE KEY UPDATE 的交叉死锁
        valid.sort(Comparator.comparing(Delta::receiverId).thenComparing(Delta::senderId));
        List<Object[]> args = new ArrayList<>(valid.size());
        for (Delta delta : valid) {
            args.add(new Object[]{delta.receiverId(), delta.senderId(), delta.count()});
        }
        // 整批一次 batchUpdate：300 个会话只产生一次批量执行，而不是 300 次往返
        jdbcTemplate.batchUpdate(INCREASE_SQL, args);
    }

    /** 接收者总未读：一次 SUM，走主键前缀 (receiver_id)。 */
    @Override
    public long totalOf(Long receiverId) {
        if (receiverId == null) {
            return 0;
        }
        return Math.max(0, repository.sumUnreadCount(receiverId));
    }

    /**
     * 批量接收者总未读：一条 GROUP BY 聚合替代逐个 SUM。
     *
     * <p>没有未读行的接收者不会出现在 SQL 结果里，也不放进返回 Map——
     * 由调用方统一补 0，保持「每个 receiverId 都有值」的对外语义。</p>
     */
    @Override
    public Map<Long, Long> totalsOf(Collection<Long> receiverIds) {
        Map<Long, Long> result = new HashMap<>();
        if (receiverIds == null || receiverIds.isEmpty()) {
            return result;
        }
        for (Object[] row : repository.sumUnreadCountByReceiverIds(receiverIds)) {
            Long receiverId = ((Number) row[0]).longValue();
            long total = row[1] == null ? 0L : ((Number) row[1]).longValue();
            result.put(receiverId, Math.max(0, total));
        }
        return result;
    }

    /** 单会话未读：主键点查。 */
    @Override
    public long countOf(Long receiverId, Long senderId) {
        if (receiverId == null || senderId == null) {
            return 0;
        }
        return repository.findByReceiverIdAndSenderId(receiverId, senderId)
                .map(row -> (long) Math.max(0, row.getUnreadCount()))
                .orElse(0L);
    }

    /** 批量会话未读：一条 IN 查询，替代逐个联系人 COUNT。 */
    @Override
    public Map<Long, Long> countsOf(Long receiverId, Collection<Long> senderIds) {
        Map<Long, Long> result = new HashMap<>();
        if (receiverId == null || senderIds == null || senderIds.isEmpty()) {
            return result;
        }
        for (ConversationUnread row : repository.findByReceiverIdAndSenderIdIn(receiverId, senderIds)) {
            result.put(row.getSenderId(), (long) Math.max(0, row.getUnreadCount()));
        }
        return result;
    }

    /** 清单个会话：只改一行，避免按 30 条一批回写主表。 */
    @Transactional
    @Override
    public void clearConversation(Long receiverId, Long senderId) {
        if (receiverId == null || senderId == null) {
            return;
        }
        repository.clearConversation(receiverId, senderId);
    }

    /** 消息被撤回（物理删除）后，把接收方该会话的未读数减 1，最低减到 0。 */
    @Transactional
    @Override
    public void decrementConversation(Long receiverId, Long senderId) {
        if (receiverId == null || senderId == null) {
            return;
        }
        repository.decrease(receiverId, senderId, 1);
    }

    /** 一键已读：只动该接收者的会话行（数量级 = 会话数）。 */
    @Transactional
    @Override
    public void clearAll(Long receiverId) {
        if (receiverId == null) {
            return;
        }
        repository.clearAll(receiverId);
    }

    /** 还有未读的会话列表，供控制层展示。 */
    @Override
    public List<Map<String, Object>> listUnreadConversations(Long receiverId) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (receiverId == null) {
            return result;
        }
        for (ConversationUnread row : repository
                .findByReceiverIdAndUnreadCountGreaterThanOrderByUnreadCountDesc(receiverId, 0)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("senderId", row.getSenderId());
            item.put("unreadCount", row.getUnreadCount());
            result.add(item);
        }
        return result;
    }
}
