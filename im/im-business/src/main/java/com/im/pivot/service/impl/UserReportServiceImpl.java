package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.pivot.entity.User;
import com.im.pivot.entity.UserReport;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.repository.UserReportRepository;
import com.im.pivot.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 用户举报服务
 */
@Service
@RequiredArgsConstructor
public class UserReportServiceImpl implements UserReportService {
    private final UserReportRepository userReportRepository;
    private final UserRepository userRepository;
    private final NicknameService nicknameService;

    /** 提交举报：校验被举报人存在后落库。 */
    @Override
    public UserReport submitReport(String reportedUsername, String reportReason, String reporterUsername) {
        if (reportedUsername == null || reportedUsername.trim().isEmpty()) {
            throw new BusinessException("被举报账户号不能为空");
        }

        Optional<User> userOpt = userRepository.findByUsername(reportedUsername);
        if (userOpt.isEmpty()) {
            throw new BusinessException("被举报账户不存在");
        }

        UserReport report = new UserReport();
        report.setReportedUserId(userOpt.get().getId());
        report.setReporterUsername(reporterUsername);
        report.setReportReason(reportReason);
        report.setReportTime(LocalDateTime.now());
        report.setApprovalStatus("处理中");
        return createReport(report);
    }

    /** 创建举报记录并校验必填项。 */
    @Override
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

    /** 我提交的举报（回填双方昵称与账户号）。 */
    @Override
    public List<UserReport> getMyReports(String reporterUsername) {
        return fillNickname(userReportRepository.findByReporterUsername(reporterUsername));
    }

    /** 撤回举报；返回 false 表示举报不存在或已被处理。 */
    @Override
    public boolean withdrawReport(Long id, String reporter) {
        return userReportRepository.withdrawReport(id, reporter) > 0;
    }

    /** 管理端全部举报。 */
    @Override
    public List<UserReport> getAllReports() {
        return fillNickname(userReportRepository.findAllByOrderByReportTimeDesc());
    }

    /** 管理端待处理举报。 */
    @Override
    public List<UserReport> getPendingReports() {
        return fillNickname(userReportRepository.findByApprovalStatusOrderByReportTimeDesc("处理中"));
    }

    /** 管理端处理举报；返回 false 表示举报不存在或状态已变更。 */
    @Transactional
    @Override
    public boolean processReport(Long id, String status, String approver, String punishment, String reason) {
        return process(id, status, approver, punishment, reason);
    }

    /**
     * 处理举报：更新状态，必要时封禁被举报人
     */
    private boolean process(Long id, String status, String approver, String punishment, String reason) {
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

        /**
         * 如果举报被标记为"已处理"，封禁被举报用户
         */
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

    /**
     * 回填举报人/被举报人昵称（不落库），账户号字段保持不变。
     * 被举报人只有 userId，昵称走本地缓存查询。
     */
    private List<UserReport> fillNickname(List<UserReport> reports) {
        if (reports == null) {
            return null;
        }
        for (UserReport report : reports) {
            if (report == null) {
                continue;
            }
            report.setReporterNickname(nicknameService.of(report.getReporterUsername()));
            String reportedNickname = nicknameService.ofUserId(report.getReportedUserId());
            report.setReportedNickname(reportedNickname != null ? reportedNickname : "");
            /**
             * 表里只有被举报人 ID，管理端要展示账户号，这里一次性反查补齐
             */
            if (report.getReportedUserId() != null) {
                report.setReportedUsername(userRepository.findById(report.getReportedUserId())
                        .map(User::getUsername).orElse(""));
            }
        }
        return reports;
    }
}
