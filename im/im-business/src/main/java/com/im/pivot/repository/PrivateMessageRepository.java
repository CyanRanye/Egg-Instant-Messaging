package com.im.pivot.repository;

import com.im.pivot.entity.PrivateMessage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.util.Collection;
import java.util.List;

/**
 * 私聊消息仓库接口
 */
public interface PrivateMessageRepository extends JpaRepository<PrivateMessage, Long> {
    // 分页查询聊天历史（按时间降序，最新的在前，同秒按id降序）
    @Query("SELECT m FROM PrivateMessage m WHERE " +
            "(m.senderId = :user1 AND m.receiverId = :user2) OR " +
            "(m.senderId = :user2 AND m.receiverId = :user1) " +
            "ORDER BY m.sentTime DESC, m.id DESC")
    Page<PrivateMessage> findConversationByPage(
            @Param("user1") Long user1,
            @Param("user2") Long user2,
            Pageable pageable);

    // 查询比指定时间更早的消息（用于上拉加载历史）
    @Query("SELECT m FROM PrivateMessage m WHERE " +
            "((m.senderId = :user1 AND m.receiverId = :user2) OR " +
            "(m.senderId = :user2 AND m.receiverId = :user1)) AND " +
            "m.sentTime < :beforeTime " +
            "ORDER BY m.sentTime DESC, m.id DESC")
    Page<PrivateMessage> findConversationBeforeTime(
            @Param("user1") Long user1,
            @Param("user2") Long user2,
            @Param("beforeTime") java.time.LocalDateTime beforeTime,
            Pageable pageable);

    // 带ID平局决胜的查询（解决同秒消息边界丢失问题）
    @Query("SELECT m FROM PrivateMessage m WHERE " +
            "((m.senderId = :user1 AND m.receiverId = :user2) OR " +
            "(m.senderId = :user2 AND m.receiverId = :user1)) AND " +
            "(m.sentTime < :beforeTime OR (m.sentTime = :beforeTime AND m.id < :lastDisplayedId)) " +
            "ORDER BY m.sentTime DESC, m.id DESC")
    List<PrivateMessage> findConversationBeforeTimeWithTiebreaker(
            @Param("user1") Long user1,
            @Param("user2") Long user2,
            @Param("beforeTime") java.time.LocalDateTime beforeTime,
            @Param("lastDisplayedId") Long lastDisplayedId,
            Pageable pageable);

    // 查询比指定时间更新的消息（用于下拉加载新消息）
    @Query("SELECT m FROM PrivateMessage m WHERE " +
            "((m.senderId = :user1 AND m.receiverId = :user2) OR " +
            "(m.senderId = :user2 AND m.receiverId = :user1)) AND " +
            "m.sentTime > :afterTime " +
            "ORDER BY m.sentTime ASC, m.id ASC")
    List<PrivateMessage> findConversationAfterTime(
            @Param("user1") Long user1,
            @Param("user2") Long user2,
            @Param("afterTime") java.time.LocalDateTime afterTime);

    // 获取对话消息总数
    @Query("SELECT COUNT(m) FROM PrivateMessage m WHERE " +
            "(m.senderId = :user1 AND m.receiverId = :user2) OR " +
            "(m.senderId = :user2 AND m.receiverId = :user1)")
    long countConversation(
            @Param("user1") Long user1,
            @Param("user2") Long user2);

    // 上线补发：最近 200 条（已读状态已不落主表，未读数改由 conversation_unread 维护）

    @Transactional
    @Modifying
    @Query("DELETE FROM PrivateMessage m WHERE m.id = :id AND m.senderId = :senderId")
    int deleteMessageByIdAndSenderId(
            @Param("id") Long id,
            @Param("senderId") Long senderId);

    /**
     * 每个会话只取最新一条消息（含双向），供会话列表摘要一次性填充。
     * ROW_NUMBER 按「对端用户」分区、时间倒序取第一条；撤回是物理删除，自然不会出现。
     */
    @Query(value = """
            SELECT u.username AS peer,
                   pm.sender_id AS senderId,
                   pm.content AS content,
                   pm.tp AS tp,
                   pm.sent_time AS sentTime,
                   pm.msg_type AS msgType
            FROM (
                SELECT pm1.id, pm1.sender_id, pm1.receiver_id, pm1.content, pm1.tp, pm1.msg_type, pm1.sent_time,
                       ROW_NUMBER() OVER (
                           PARTITION BY IF(pm1.sender_id = :userId, pm1.receiver_id, pm1.sender_id)
                           ORDER BY pm1.sent_time DESC, pm1.id DESC
                       ) AS rn
                FROM private_messages pm1
                WHERE pm1.sender_id = :userId OR pm1.receiver_id = :userId
            ) pm
            JOIN users u ON u.id = IF(pm.sender_id = :userId, pm.receiver_id, pm.sender_id)
            WHERE pm.rn = 1
            """, nativeQuery = true)
    List<Object[]> findLatestPerConversation(@Param("userId") Long userId);
}
