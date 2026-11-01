package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.R;
import com.im.pivot.entity.Feedback;
import com.im.pivot.service.FeedbackService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

/**
 * 反馈控制器
 */
@RestController
@RequestMapping("/api/feedback")
@RequiredArgsConstructor
public class FeedbackController {
    private final FeedbackService feedbackService;

    /**
     * 提交反馈
     */
    @PostMapping("/submit")
    @EncryptedApi
    public R<?> submitFeedback(@RequestBody Feedback feedback,
                               @RequestHeader("X-Username") String username) {
        return R.ok(feedbackService.submitFeedback(feedback, username));
    }

    /**
     * 我的反馈列表
     */
    @GetMapping("/my-feedbacks")
    @EncryptedApi
    public R<List<Feedback>> getMyFeedbacks(@RequestHeader("X-Username") String username) {
        return R.ok(feedbackService.getMyFeedbacks(username));
    }

    /**
     * 修改自己的反馈内容
     */
    @PostMapping("/update/{id}")
    @EncryptedApi
    public R<?> updateFeedback(@PathVariable Long id,
                               @RequestBody Map<String, String> requestBody,
                               @RequestHeader("X-Username") String username) {
        return feedbackService.updateFeedback(id, username, requestBody.get("content"))
                ? R.ok()
                : R.badRequest("更新反馈失败，可能反馈不存在或已被处理");
    }

    /**
     * 删除自己的反馈
     */
    @PostMapping("/delete/{id}")
    @EncryptedApi
    public R<?> deleteFeedback(@PathVariable Long id,
                               @RequestHeader("X-Username") String username) {
        return feedbackService.deleteFeedback(id, username)
                ? R.ok()
                : R.badRequest("删除反馈失败，可能反馈不存在或已被处理");
    }

    /**
     * 已采纳的反馈（对用户公开展示）
     */
    @GetMapping("/user/accepted")
    public R<List<Feedback>> getAcceptedFeedbacks() {
        return R.ok(feedbackService.getAcceptedFeedbacks());
    }

    /**
     * 管理端查看全部反馈
     */
    @GetMapping("/admin/all")
    @EncryptedApi
    public R<List<Feedback>> getAllFeedbacks(@RequestHeader("X-Username") String username) {
        return R.ok(feedbackService.getAllFeedbacks());
    }

    /**
     * 管理端处理反馈
     */
    @PostMapping("/admin/process/{id}")
    @EncryptedApi
    public R<?> processFeedback(@PathVariable Long id,
                                @RequestBody Map<String, String> requestBody,
                                @RequestHeader("X-Username") String username) {
        Boolean isAccepted = Boolean.valueOf(requestBody.get("isAccepted"));
        String adminComment = requestBody.get("adminComment");
        return feedbackService.processFeedback(id, isAccepted, adminComment)
                ? R.ok()
                : R.badRequest("处理失败，可能反馈不存在或已被处理");
    }

    /**
     * 管理端删除反馈
     */
    @PostMapping("/admin/delete/{id}")
    @EncryptedApi
    public R<?> adminDeleteFeedback(@PathVariable Long id,
                                    @RequestHeader("X-Username") String username) {
        feedbackService.adminDeleteFeedback(id);
        return R.ok();
    }
}
