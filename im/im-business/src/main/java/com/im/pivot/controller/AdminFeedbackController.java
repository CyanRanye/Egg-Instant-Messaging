package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.R;
import com.im.pivot.entity.Feedback;
import com.im.pivot.security.AdminPrincipal;
import com.im.pivot.security.CurrentAdmin;
import com.im.pivot.service.FeedbackService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 管理端反馈处理接口。
 */
@RestController
@RequestMapping("/api/admin/feedback")
@RequiredArgsConstructor
public class AdminFeedbackController {
    private final FeedbackService feedbackService;

    /**
     * 查看全部反馈
     */
    @GetMapping("/all")
    @EncryptedApi
    public R<List<Feedback>> getAllFeedbacks(@CurrentAdmin AdminPrincipal admin) {
        return R.ok(feedbackService.getAllFeedbacks());
    }

    /**
     * 处理反馈
     */
    @PostMapping("/process/{id}")
    @EncryptedApi
    public R<?> processFeedback(@PathVariable Long id,
                                @RequestBody Map<String, String> requestBody,
                                @CurrentAdmin AdminPrincipal admin) {
        Boolean isAccepted = Boolean.valueOf(requestBody.get("isAccepted"));
        String adminComment = requestBody.get("adminComment");
        return feedbackService.processFeedback(id, isAccepted, adminComment)
                ? R.ok()
                : R.badRequest("处理失败，可能反馈不存在或已被处理");
    }

    /**
     * 删除反馈
     */
    @PostMapping("/delete/{id}")
    @EncryptedApi
    public R<?> adminDeleteFeedback(@PathVariable Long id,
                                    @CurrentAdmin AdminPrincipal admin) {
        feedbackService.adminDeleteFeedback(id);
        return R.ok();
    }
}
