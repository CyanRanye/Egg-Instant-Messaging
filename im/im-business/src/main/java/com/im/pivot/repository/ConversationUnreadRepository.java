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
 * <p>回退与清零用原生 SQL：JPA 表达不了 {@code GREATEST(x-1, 0)}，
 * 而这句正好是"一行一句话"解决未读回退的关键。</p>
 *
 * <p>未读累加不在这里：整批会话数可能是几百，逐条走 JPA 会变成几百次往返，
 * 由 {@code ConversationUnreadServiceImpl} 用 {@code JdbcTemplate.batchUpdate} 统一批量写入。</p>
 *
 * <p>写方法需要调用方提供事务（{@link com.im.pivot.service.ConversationUnreadService} 已加）。</p>
 */
public interface ConversationUnreadRepository extends JpaRepository<ConversationUnread, ConversationUnreadId> {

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

    /**
     * 批量总未读：一条 GROUP BY 聚合取多个接收者的总未读，
     * 替代「每个 receiverId 一次 SUM」的 N+1。
     *
     * <p>返回 {@code Object[]{receiver_id, SUM(unread_count)}}；
     * 没有未读行的接收者不会出现在结果里，由调用方补 0。</p>
     */
    @Query(value = "SELECT receiver_id, COALESCE(SUM(unread_count), 0) FROM conversation_unread "
            + "WHERE receiver_id IN (:receiverIds) GROUP BY receiver_id", nativeQuery = true)
    List<Object[]> sumUnreadCountByReceiverIds(@Param("receiverIds") Collection<Long> receiverIds);

    Optional<ConversationUnread> findByReceiverIdAndSenderId(Long receiverId, Long senderId);

    /** 批量查多个会话的未读数：一条 IN 查询直接查小表（没有 Redis 缓存层） */
    List<ConversationUnread> findByReceiverIdAndSenderIdIn(Long receiverId, Collection<Long> senderIds);

    /** 还有未读的会话列表，按未读数降序 */
    List<ConversationUnread> findByReceiverIdAndUnreadCountGreaterThanOrderByUnreadCountDesc(
            Long receiverId, int unreadCount);
}
