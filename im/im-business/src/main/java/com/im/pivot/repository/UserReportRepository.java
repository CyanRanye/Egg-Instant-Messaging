package com.im.pivot.repository;

import com.im.pivot.entity.UserReport;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户举报仓库接口
 */
public interface UserReportRepository extends JpaRepository<UserReport, Long> {
    List<UserReport> findByReporterUsername(String reporterUsername);

    List<UserReport> findByReportedUserId(Long reportedUserId);

    /**
     * 管理端举报分页查询：状态与关键词均可为空（空表示不过滤）。
     * 关键词同时匹配双方账户号、昵称和举报原因。
     */
    @Query(value = "SELECT r FROM UserReport r " +
            "WHERE (:status IS NULL OR r.approvalStatus = :status) " +
            "AND (:keyword IS NULL OR " +
            "LOWER(r.reporterUsername) LIKE CONCAT('%', :keyword, '%') " +
            "OR LOWER(r.reportedUsername) LIKE CONCAT('%', :keyword, '%') " +
            "OR LOWER(r.reportReason) LIKE CONCAT('%', :keyword, '%') " +
            "OR r.reportedUserId IN (SELECT u.id FROM User u WHERE LOWER(COALESCE(NULLIF(u.nickname, ''), u.username)) LIKE CONCAT('%', :keyword, '%')) " +
            "OR r.reporterUsername IN (SELECT u.username FROM User u WHERE LOWER(COALESCE(NULLIF(u.nickname, ''), u.username)) LIKE CONCAT('%', :keyword, '%')))",
            countQuery = "SELECT COUNT(r) FROM UserReport r " +
            "WHERE (:status IS NULL OR r.approvalStatus = :status) " +
            "AND (:keyword IS NULL OR " +
            "LOWER(r.reporterUsername) LIKE CONCAT('%', :keyword, '%') " +
            "OR LOWER(r.reportedUsername) LIKE CONCAT('%', :keyword, '%') " +
            "OR LOWER(r.reportReason) LIKE CONCAT('%', :keyword, '%') " +
            "OR r.reportedUserId IN (SELECT u.id FROM User u WHERE LOWER(COALESCE(NULLIF(u.nickname, ''), u.username)) LIKE CONCAT('%', :keyword, '%')) " +
            "OR r.reporterUsername IN (SELECT u.username FROM User u WHERE LOWER(COALESCE(NULLIF(u.nickname, ''), u.username)) LIKE CONCAT('%', :keyword, '%')))")
    Page<UserReport> findAdminReports(@Param("status") String status,
                                      @Param("keyword") String keyword,
                                      Pageable pageable);

    @Modifying
    @Transactional
    @Query("UPDATE UserReport r SET r.approvalStatus = '已撤回' WHERE r.id = :id AND r.reporterUsername = :reporter AND r.approvalStatus = '处理中'")
    int withdrawReport(@Param("id") Long id, @Param("reporter") String reporter);

    @Modifying
    @Transactional
    @Query("UPDATE UserReport r SET r.approvalStatus = :status, r.approver = :approver, r.punishment = :punishment, r.banExpireTime = :banExpireTime, r.rejectionReason = :reason WHERE r.id = :id AND r.approvalStatus = '处理中'")
    int processReport(@Param("id") Long id,
                      @Param("status") String status,
                      @Param("approver") String approver,
                      @Param("punishment") String punishment,
                      @Param("banExpireTime") LocalDateTime banExpireTime,
                      @Param("reason") String reason);
}
