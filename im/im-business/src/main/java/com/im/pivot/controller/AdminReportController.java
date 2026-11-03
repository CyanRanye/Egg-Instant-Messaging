package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.R;
import com.im.pivot.entity.UserReport;
import com.im.pivot.security.AdminPrincipal;
import com.im.pivot.security.CurrentAdmin;
import com.im.pivot.service.UserReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 管理端举报处理接口。
 */
@RestController
@RequestMapping("/api/admin/reports")
@RequiredArgsConstructor
public class AdminReportController {
    private final UserReportService userReportService;

    /**
     * 全部举报
     */
    @GetMapping("/all")
    @EncryptedApi
    public R<List<UserReport>> getAllReports(@CurrentAdmin AdminPrincipal admin) {
        return R.ok(userReportService.getAllReports());
    }

    /**
     * 待处理举报
     */
    @GetMapping("/pending")
    @EncryptedApi
    public R<List<UserReport>> getPendingReports(@CurrentAdmin AdminPrincipal admin) {
        return R.ok(userReportService.getPendingReports());
    }

    /**
     * 处理举报
     */
    @PostMapping("/process/{id}")
    @EncryptedApi
    public R<?> processReport(@PathVariable Long id,
                              @RequestBody Map<String, String> requestBody,
                              @CurrentAdmin AdminPrincipal admin) {
        return userReportService.processReport(
                id,
                requestBody.get("status"),
                requestBody.get("approver"),
                requestBody.get("punishment"),
                requestBody.get("reason"))
                ? R.ok()
                : R.badRequest("处理失败，可能举报不存在或状态已变更");
    }
}
