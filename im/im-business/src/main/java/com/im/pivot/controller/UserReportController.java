package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.R;
import com.im.pivot.entity.UserReport;
import com.im.pivot.service.UserReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

/**
 * 用户举报控制器
 */
@RestController
@RequestMapping("/api/report")
@RequiredArgsConstructor
public class UserReportController {
    private final UserReportService userReportService;

    /**
     * 提交举报
     */
    @PostMapping("/submit")
    @EncryptedApi
    public R<?> submitReport(@RequestBody Map<String, Object> requestBody,
                             @RequestHeader("X-Username") String username) {
        String reportedUsername = (String) requestBody.get("reportedUsername");
        String reportReason = (String) requestBody.get("reportReason");
        String evidencePath = (String) requestBody.get("evidencePath");
        return R.ok(userReportService.submitReport(reportedUsername, reportReason, evidencePath, username));
    }

    /**
     * 我提交的举报
     */
    @GetMapping("/my-reports")
    @EncryptedApi
    public R<List<UserReport>> getMyReports(@RequestHeader("X-Username") String username) {
        return R.ok(userReportService.getMyReports(username));
    }

    /**
     * 撤回举报
     */
    @PostMapping("/withdraw/{id}")
    @EncryptedApi
    public R<?> withdrawReport(@PathVariable Long id,
                               @RequestHeader("X-Username") String username) {
        return userReportService.withdrawReport(id, username)
                ? R.ok()
                : R.badRequest("撤回举报失败，可能举报不存在或已被处理");
    }
}
