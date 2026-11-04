package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.entity.UserReport;
import com.im.pivot.security.AdminPrincipal;
import com.im.pivot.security.CurrentAdmin;
import com.im.pivot.service.UserReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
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
     * 分页查询举报：status 可选（处理中/已处理/已驳回/已撤回），keyword 可选。
     */
    @GetMapping
    @EncryptedApi
    public R<PageResult<UserReport>> getReports(@CurrentAdmin AdminPrincipal admin,
                                                @RequestParam(required = false) String status,
                                                @RequestParam(required = false) String keyword,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "10") int size) {
        return R.ok(userReportService.getReports(status, keyword, page, size));
    }

    /**
     * 处理举报：封禁需填封禁原因与封禁到期时间，驳回需填驳回原因
     */
    @PostMapping("/process/{id}")
    @EncryptedApi
    public R<?> processReport(@PathVariable Long id,
                              @RequestBody Map<String, Object> requestBody,
                              @CurrentAdmin AdminPrincipal admin) {
        String status = stringValue(requestBody.get("status"));
        String reason = stringValue(requestBody.get("reason"));
        if (reason.isBlank()) {
            // 兼容旧前端字段：处罚情况即封禁原因
            reason = stringValue(requestBody.get("punishment"));
        }
        String approver = stringValue(requestBody.get("approver"));
        if (approver.isBlank()) {
            approver = admin.username();
        }
        LocalDateTime banExpireTime = dateTimeValue(requestBody.get("banExpireTime"));

        return userReportService.processReport(id, status, approver, reason, banExpireTime)
                ? R.ok()
                : R.badRequest("处理失败，可能举报不存在或状态已变更");
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    /**
     * 解析前端传入的封禁到期时间，兼容本地时间、带时区时间和 UTC 时间三种格式。
     */
    private LocalDateTime dateTimeValue(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim().replace(' ', 'T');
        if (text.isEmpty()) {
            return null;
        }
        try {
            return LocalDateTime.parse(text);
        } catch (DateTimeParseException ignored) {
            // 继续尝试带时区格式
        }
        try {
            return OffsetDateTime.parse(text).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            // 继续尝试 UTC 格式
        }
        try {
            return Instant.parse(text).atZone(ZoneId.systemDefault()).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }
}
