package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.pivot.service.FeedbackService;
import com.im.pivot.service.NicknameService;
import com.im.pivot.entity.Feedback;
import com.im.common.result.R;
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
    private final NicknameService nicknameService;

    @PostMapping("/submit")
    @EncryptedApi
    public R<?> submitFeedback(@RequestBody Feedback feedback,
                                            @RequestHeader("X-Username") String username) {
        feedback.setUsername(username);
        Feedback saved = feedbackService.createFeedback(feedback);
        return R.ok(saved);
    }

    @GetMapping("/my-feedbacks")
    @EncryptedApi
    public R<List<Feedback>> getMyFeedbacks(
            @RequestHeader("X-Username") String username) {
        List<Feedback> feedbacks = feedbackService.getFeedbacksByUser(username);
        fillNickname(feedbacks);
        return R.ok(feedbacks);
    }

    @PostMapping("/update/{id}")
    @EncryptedApi
    public R<?> updateFeedback(@PathVariable Long id,
                                            @RequestBody Map<String, String> requestBody,
                                            @RequestHeader("X-Username") String username) {
        String content = requestBody.get("content");

        boolean success = feedbackService.updateFeedback(id, username, content);
        if (success) {
            return R.ok();
        } else {
            return R.badRequest("更新反馈失败，可能反馈不存在或已被处理");
        }
    }

    @PostMapping("/delete/{id}")
    @EncryptedApi
    public R<?> deleteFeedback(@PathVariable Long id,
                                            @RequestHeader("X-Username") String username) {

        boolean success = feedbackService.deleteFeedback(id, username);
        if (success) {
            return R.ok();
        } else {
            return R.badRequest("删除反馈失败，可能反馈不存在或已被处理");
        }
    }
    @GetMapping("/user/accepted")
    public R<List<Feedback>> getAcceptedFeedbacks() {
        List<Feedback> acceptedFeedbacks = feedbackService.getAcceptedFeedbacks();
        fillNickname(acceptedFeedbacks);
        return R.ok(acceptedFeedbacks);
    }

    @GetMapping("/admin/all")
    @EncryptedApi
    public R<List<Feedback>> getAllFeedbacks(
            @RequestHeader("X-Username") String username) {
        List<Feedback> feedbacks = feedbackService.getAllFeedbacks();
        fillNickname(feedbacks);
        return R.ok(feedbacks);
    }

    @PostMapping("/admin/process/{id}")
    @EncryptedApi
    public R<?> processFeedback(
            @PathVariable Long id,
            @RequestBody Map<String, String> requestBody,
            @RequestHeader("X-Username") String username) {

        Boolean isAccepted = Boolean.valueOf(requestBody.get("isAccepted"));
        String adminComment = requestBody.get("adminComment");

        try {
            boolean success = feedbackService.processFeedback(id, isAccepted, adminComment);

            if (success) {
                return R.ok();
            } else {
                return R.badRequest("处理失败，可能反馈不存在或已被处理");
            }
        } catch (IllegalArgumentException e) {
            return R.badRequest(e.getMessage());
        }
    }

    /** 回填提交人昵称：反馈表只存账户号，昵称按当前值展示，改名后历史反馈也跟着变 */
    private void fillNickname(List<Feedback> feedbacks) {
        if (feedbacks == null) {
            return;
        }
        for (Feedback feedback : feedbacks) {
            if (feedback != null) {
                feedback.setNickname(nicknameService.of(feedback.getUsername()));
            }
        }
    }

    @PostMapping("/admin/delete/{id}")
    @EncryptedApi
    public R<?> adminDeleteFeedback(@PathVariable Long id,
                                                 @RequestHeader("X-Username") String username) {
        feedbackService.deleteFeedback(id, "admin");
        return R.ok();
    }
}