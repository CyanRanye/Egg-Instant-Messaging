package com.im.pivot.service;

import com.im.pivot.entity.UserReport;
import com.im.pivot.entity.User;
import com.im.pivot.repository.UserReportRepository;
import com.im.pivot.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户举报服务
 */
@Service
@RequiredArgsConstructor
public class UserReportService {
    private final UserReportRepository userReportRepository;
    private final UserRepository userRepository;

    public UserReport createReport(UserReport report) {
        if (report.getReportedUserId() == null) {
            throw new IllegalArgumentException("被举报用户ID不能为空");
        }
        if (report.getReportReason() == null || report.getReportReason().trim().isEmpty()) {
            throw new IllegalArgumentException("举报理由不能为空");
        }

        report.setReportTime(LocalDateTime.now());
        report.setApprovalStatus("处理中");
        return userReportRepository.save(report);
    }

    public List<UserReport> getReportsByReporter(String reporterUsername) {
        return userReportRepository.findByReporterUsername(reporterUsername);
    }

    public boolean withdrawReport(Long id, String reporter) {
        int updated = userReportRepository.withdrawReport(id, reporter);
        return updated > 0;
    }

    public List<UserReport> getAllReports() {
        return userReportRepository.findAllByOrderByReportTimeDesc();
    }

    public List<UserReport> getPendingReports() {
        return userReportRepository.findByApprovalStatusOrderByReportTimeDesc("处理中");
    }

    @Transactional
    public boolean processReport(Long id, String status, String approver, String punishment, String reason) {
        if (!"已处理".equals(status) && !"已驳回".equals(status)) {
            throw new IllegalArgumentException("无效的处理状态");
        }

        if ("已驳回".equals(status) && (reason == null || reason.trim().isEmpty())) {
            throw new IllegalArgumentException("驳回举报必须填写原因");
        }

        if ("已处理".equals(status) && (punishment == null || punishment.trim().isEmpty())) {
            throw new IllegalArgumentException("处理举报必须填写处罚情况");
        }

        int updated = userReportRepository.processReport(
                id, status, approver, punishment, reason);

        // 如果举报被标记为"已处理"，封禁被举报用户
        if (updated > 0 && "已处理".equals(status)) {
            userReportRepository.findById(id).ifPresent(report -> {
                userRepository.findById(report.getReportedUserId()).ifPresent(user -> {
                    user.setIsBanned(true);
                    userRepository.save(user);
                });
            });
        }

        return updated > 0;
    }
}
