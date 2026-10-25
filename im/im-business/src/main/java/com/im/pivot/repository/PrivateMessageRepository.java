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

    @Query("SELECT m FROM PrivateMessage m WHERE m.receiverId = :receiverId AND m.isRead = false")
    List<PrivateMessage> findByReceiverIdAndIsReadFalse(
            @Param("receiverId") Long receiverId);

    long countByReceiverIdAndIsReadFalse(
            @Param("receiverId") Long receiverId);

    // 一次性统计接收者到多个发送者的未读数，替代逐个联系人 COUNT（避免 N+1）
    @Query("SELECT m.senderId, COUNT(m) FROM PrivateMessage m WHERE " +
            "m.receiverId = :receiverId AND m.isRead = false AND m.senderId IN :senderIds " +
            "GROUP BY m.senderId")
    List<Object[]> countUnreadBySenderIds(
            @Param("receiverId") Long receiverId,
            @Param("senderIds") Collection<Long> senderIds);

    long countByReceiverIdAndSenderIdAndIsReadFalse(
            @Param("receiverId") Long receiverId,
            @Param("senderId") Long senderId);

    @Query("SELECT m FROM PrivateMessage m WHERE " +
            "m.receiverId = :receiverId AND m.senderId = :senderId AND m.isRead = false")
    List<PrivateMessage> findByReceiverIdAndSenderIdAndIsReadFalse(
            @Param("receiverId") Long receiverId,
            @Param("senderId") Long senderId);

    // 分页查询未读消息ID（仅查ID，不加载整个实体）
    @Query("SELECT m.id FROM PrivateMessage m WHERE " +
            "m.receiverId = :receiverId AND m.senderId = :senderId AND m.isRead = false")
    Page<Long> findUnreadMessageIdsByPage(
            @Param("receiverId") Long receiverId,
            @Param("senderId") Long senderId,
            Pageable pageable);

    // 批量按ID标记已读
    @Transactional
    @Modifying
    @Query("UPDATE PrivateMessage m SET m.isRead = true WHERE m.id IN :ids")
    int markAsReadByIds(@Param("ids") List<Long> ids);

    // 单条已读：只更新属于当前接收方的消息，避免先 SELECT 再 save
    @Transactional
    @Modifying
    @Query("UPDATE PrivateMessage m SET m.isRead = true WHERE m.id = :id AND m.receiverId = :receiverId")
    int markAsReadByIdAndReceiver(@Param("id") Long id, @Param("receiverId") Long receiverId);

    // 一键已读：把当前接收方的所有未读消息一次性标记为已读
    @Transactional
    @Modifying
    @Query("UPDATE PrivateMessage m SET m.isRead = true WHERE m.receiverId = :receiverId AND m.isRead = false")
    int markAllAsReadByReceiverId(@Param("receiverId") Long receiverId);

    // 某会话未读数（Redis 缓存 miss 时回源）已在上方定义

    // 上线补发：最多 200 条，避免一次加载全部未读
    List<PrivateMessage> findTop200ByReceiverIdAndIsReadFalseOrderBySentTimeAsc(Long receiverId);

    @Transactional
    @Modifying
    @Query("DELETE FROM PrivateMessage m WHERE m.id = :id AND m.senderId = :senderId")
    int deleteMessageByIdAndSenderId(
            @Param("id") Long id,
            @Param("senderId") Long senderId);
}
