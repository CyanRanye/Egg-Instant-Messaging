package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.pivot.repository.UserReportRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.UserReportService;
import com.im.pivot.entity.UserReport;
import com.im.pivot.entity.User;
import com.im.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 用户举报控制器
 */
@RestController
@RequestMapping("/api/report")
@RequiredArgsConstructor
public class UserReportController {
    private final UserReportService userReportService;
    private final UserReportRepository userReportRepository;
    private final UserRepository userRepository;

    @PostMapping("/submit")
    @EncryptedApi
    public R<?> submitReport(@RequestBody Map<String, Object> requestBody,
                                          @RequestHeader("X-Username") String username) {
        String reportedUsername = (String) requestBody.get("reportedUsername");
        String reportReason = (String) requestBody.get("reportReason");

        if (reportedUsername == null || reportedUsername.trim().isEmpty()) {
            return R.badRequest("被举报用户名不能为空");
        }

        Optional<User> userOpt = userRepository.findByUsername(reportedUsername);
        if (userOpt.isEmpty()) {
            return R.badRequest("被举报用户不存在");
        }

        UserReport report = new UserReport();
        report.setReportedUserId(userOpt.get().getId());
        report.setReporterUsername(username);
        report.setReportReason(reportReason);
        report.setReportTime(LocalDateTime.now());
        report.setApprovalStatus("处理中");
        UserReport saved = userReportService.createReport(report);
        return R.ok(saved);
    }

    @GetMapping("/my-reports")
    @EncryptedApi
    public R<List<UserReport>> getMyReports(
            @RequestHeader("X-Username") String username) {
        List<UserReport> reports = userReportService.getReportsByReporter(username);
        return R.ok(reports);
    }

    @PostMapping("/withdraw/{id}")
    @EncryptedApi
    public R<?> withdrawReport(@PathVariable Long id,
                                            @RequestHeader("X-Username") String username) {
        boolean success = userReportService.withdrawReport(id, username);
        if (success) {
            return R.ok();
        } else {
            return R.badRequest("撤回举报失败，可能举报不存在或已被处理");
        }
    }

    // 已废弃：封禁检查移至 UserController.checkBan

    @GetMapping("/admin/all")
    @EncryptedApi
    public R<List<UserReport>> getAllReports(
            @RequestHeader("X-Username") String username) {
        List<UserReport> reports = userReportService.getAllReports();
        return R.ok(reports);
    }

    @GetMapping("/admin/pending")
    @EncryptedApi
    public R<List<UserReport>> getPendingReports(
            @RequestHeader("X-Username") String username) {
        List<UserReport> reports = userReportService.getPendingReports();
        return R.ok(reports);
    }

    @PostMapping("/admin/process/{id}")
    @EncryptedApi
    public R<?> processReport(
            @PathVariable Long id,
            @RequestBody Map<String, String> requestBody,
            @RequestHeader("X-Username") String username) {

        String status = requestBody.get("status");
        String punishment = requestBody.get("punishment");
        String reason = requestBody.get("reason");
        String approver = requestBody.get("approver");

        try {
            boolean success = userReportService.processReport(
                    id, status, approver, punishment, reason);

            if (success) {
                return R.ok();
            } else {
                return R.badRequest("处理失败，可能举报不存在或状态已变更");
            }
        } catch (IllegalArgumentException e) {
            return R.badRequest(e.getMessage());
        }
    }
}
