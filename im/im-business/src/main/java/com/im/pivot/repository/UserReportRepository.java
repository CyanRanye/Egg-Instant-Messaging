package com.im.pivot.repository;

import com.im.pivot.entity.UserReport;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

/**
 * 用户举报仓库接口
 */
public interface UserReportRepository extends JpaRepository<UserReport, Long> {
    List<UserReport> findByReporterUsername(String reporterUsername);

    List<UserReport> findAllByOrderByReportTimeDesc();

    List<UserReport> findByApprovalStatusOrderByReportTimeDesc(String approvalStatus);

    List<UserReport> findByReportedUserId(Long reportedUserId);

    @Modifying
    @Transactional
    @Query("UPDATE UserReport r SET r.approvalStatus = '已撤回' WHERE r.id = :id AND r.reporterUsername = :reporter AND r.approvalStatus = '处理中'")
    int withdrawReport(@Param("id") Long id, @Param("reporter") String reporter);

    @Modifying
    @Transactional
    @Query("UPDATE UserReport r SET r.approvalStatus = :status, r.approver = :approver, r.punishment = :punishment, r.rejectionReason = :reason WHERE r.id = :id AND r.approvalStatus = '处理中'")
    int processReport(@Param("id") Long id,
                      @Param("status") String status,
                      @Param("approver") String approver,
                      @Param("punishment") String punishment,
                      @Param("reason") String reason);
}
