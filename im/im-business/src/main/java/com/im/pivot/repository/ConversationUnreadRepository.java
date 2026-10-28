package com.im.pivot.repository;

import com.im.pivot.entity.ConversationUnread;
import com.im.pivot.entity.ConversationUnreadId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 私聊会话未读计数仓库。
 *
 * <p>累加与回退用原生 SQL：JPA 表达不了 `ON DUPLICATE KEY UPDATE` 和 `GREATEST(x-1, 0)`，
 * 而这两句正好是"一行一句话"解决未读增减的关键。</p>
 *
 * <p>写方法需要调用方提供事务（{@link com.im.pivot.service.ConversationUnreadService} 已加）。</p>
 */
public interface ConversationUnreadRepository extends JpaRepository<ConversationUnread, ConversationUnreadId> {

    /**
     * 未读累加：无行则插入，有行则加上增量。
     * 单条语句完成，避免"先查再插/改"的竞态。
     */
    @Modifying
    @Query(value = "INSERT INTO conversation_unread (receiver_id, sender_id, unread_count) "
            + "VALUES (:receiverId, :senderId, :count) "
            + "ON DUPLICATE KEY UPDATE unread_count = unread_count + VALUES(unread_count)",
            nativeQuery = true)
    void increase(@Param("receiverId") Long receiverId,
                  @Param("senderId") Long senderId,
                  @Param("count") long count);

    /** 未读回退（消息被撤回时），最低减到 0 */
    @Modifying
    @Query(value = "UPDATE conversation_unread SET unread_count = GREATEST(unread_count - :count, 0) "
            + "WHERE receiver_id = :receiverId AND sender_id = :senderId",
            nativeQuery = true)
    int decrease(@Param("receiverId") Long receiverId,
                 @Param("senderId") Long senderId,
                 @Param("count") long count);

    /** 单会话清零 */
    @Modifying
    @Query("UPDATE ConversationUnread c SET c.unreadCount = 0 "
            + "WHERE c.receiverId = :receiverId AND c.senderId = :senderId")
    int clearConversation(@Param("receiverId") Long receiverId,
                          @Param("senderId") Long senderId);

    /** 该接收者全部会话清零 */
    @Modifying
    @Query("UPDATE ConversationUnread c SET c.unreadCount = 0 WHERE c.receiverId = :receiverId")
    int clearAll(@Param("receiverId") Long receiverId);

    /** 总未读：一次 SUM，走主键前缀 */
    @Query(value = "SELECT COALESCE(SUM(unread_count), 0) FROM conversation_unread "
            + "WHERE receiver_id = :receiverId", nativeQuery = true)
    long sumUnreadCount(@Param("receiverId") Long receiverId);

    Optional<ConversationUnread> findByReceiverIdAndSenderId(Long receiverId, Long senderId);

    /** 批量查多个会话的未读数（Redis miss 时回源） */
    List<ConversationUnread> findByReceiverIdAndSenderIdIn(Long receiverId, Collection<Long> senderIds);

    /** 还有未读的会话列表，按未读数降序 */
    List<ConversationUnread> findByReceiverIdAndUnreadCountGreaterThanOrderByUnreadCountDesc(
            Long receiverId, int unreadCount);
}
