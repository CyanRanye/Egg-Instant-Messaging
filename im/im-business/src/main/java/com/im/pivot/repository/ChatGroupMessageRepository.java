package com.im.pivot.repository;

import com.im.pivot.entity.ChatGroupMessage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 群聊消息仓库接口
 */
public interface ChatGroupMessageRepository extends JpaRepository<ChatGroupMessage, Long> {
    // 幂等查询:按前端 clientId 与群组定位已落库消息(MQ 重试/并发重复消费时复用)
    Optional<ChatGroupMessage> findByClientIdAndGroupId(String clientId, Long groupId);

    // 批量幂等查询:一次取出本批次里所有已落库的 clientId 对应消息,避免逐条 SELECT
    List<ChatGroupMessage> findByClientIdIn(Collection<String> clientIds);

    // 分页查询群聊消息（按时间降序，最新的在前）
    @Query("SELECT m FROM ChatGroupMessage m WHERE m.groupId = :groupId ORDER BY m.sentTime DESC, m.id DESC")
    Page<ChatGroupMessage> findConversationByPage(
            @Param("groupId") Long groupId,
            Pageable pageable);

    // 查询比指定时间更早的消息（上拉加载历史）
    @Query("SELECT m FROM ChatGroupMessage m WHERE m.groupId = :groupId AND m.sentTime < :beforeTime ORDER BY m.sentTime DESC, m.id DESC")
    Page<ChatGroupMessage> findConversationBeforeTime(
            @Param("groupId") Long groupId,
            @Param("beforeTime") LocalDateTime beforeTime,
            Pageable pageable);

    // 带ID平局决胜的查询（解决同秒消息边界丢失问题）
    @Query("SELECT m FROM ChatGroupMessage m WHERE m.groupId = :groupId AND " +
            "(m.sentTime < :beforeTime OR (m.sentTime = :beforeTime AND m.id < :lastDisplayedId)) " +
            "ORDER BY m.sentTime DESC, m.id DESC")
    List<ChatGroupMessage> findConversationBeforeTimeWithTiebreaker(
            @Param("groupId") Long groupId,
            @Param("beforeTime") LocalDateTime beforeTime,
            @Param("lastDisplayedId") Long lastDisplayedId,
            Pageable pageable);

    // 查询指定时间之后的消息（下拉加载新消息）
    @Query("SELECT m FROM ChatGroupMessage m WHERE m.groupId = :groupId AND m.sentTime > :afterTime ORDER BY m.sentTime ASC, m.id ASC")
    List<ChatGroupMessage> findConversationAfterTime(
            @Param("groupId") Long groupId,
            @Param("afterTime") LocalDateTime afterTime);

    // 获取群聊消息总数
    @Query("SELECT COUNT(m) FROM ChatGroupMessage m WHERE m.groupId = :groupId")
    long countConversation(@Param("groupId") Long groupId);

    @Query(value = "SELECT t.* FROM (" +
            " SELECT m.*, ROW_NUMBER() OVER (PARTITION BY m.group_id ORDER BY m.sent_time DESC, m.id DESC) AS rn" +
            " FROM chatql m WHERE m.group_id IN (:groupIds)) t WHERE t.rn = 1",
            nativeQuery = true)
    List<ChatGroupMessage> findLatestByGroupIds(@Param("groupIds") Collection<Long> groupIds);

    @Query("SELECT m FROM ChatGroupMessage m WHERE m.groupId = :groupId AND m.sentTime > :since ORDER BY m.sentTime ASC, m.id ASC")
    List<ChatGroupMessage> findNewMessages(@Param("groupId") Long groupId, @Param("since") LocalDateTime since);

    // ==================== 管理端群聊管理 ====================

    /** 管理端：按群分页查看全部消息（按时间倒序），不走 WSS，纯查库 */
    @Query(value = "SELECT m FROM ChatGroupMessage m WHERE m.groupId = :groupId",
            countQuery = "SELECT COUNT(m) FROM ChatGroupMessage m WHERE m.groupId = :groupId")
    Page<ChatGroupMessage> findByGroupIdForAdmin(@Param("groupId") Long groupId, Pageable pageable);

    /** 管理端：删除某群的单条消息（限定 groupId 防止越权删别群消息） */
    @Transactional
    @Modifying
    @Query("DELETE FROM ChatGroupMessage m WHERE m.id = :id AND m.groupId = :groupId")
    int deleteByIdAndGroupId(@Param("id") Long id, @Param("groupId") Long groupId);

    /**
     * 管理端：分批删除某群消息，每批最多 limit 条。
     * 用原生 SQL + LIMIT，配合「按 id 升序取前 limit 条」删除，避免大事务一次性锁死整张表。
     * 返回本批删除行数，Service 循环调用直到返回 0。
     */
    @Transactional
    @Modifying
    @Query(value = "DELETE FROM chatql WHERE id IN "
            + "(SELECT id FROM (SELECT id FROM chatql WHERE group_id = :groupId ORDER BY id ASC LIMIT :batchSize) t)",
            nativeQuery = true)
    int deleteBatchByGroupId(@Param("groupId") Long groupId, @Param("batchSize") int batchSize);
}
