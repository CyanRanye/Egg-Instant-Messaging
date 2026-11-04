package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.pivot.entity.Feedback;
import com.im.pivot.repository.FeedbackRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 反馈服务
 */
@Service
@RequiredArgsConstructor
public class FeedbackServiceImpl implements FeedbackService {
    private final FeedbackRepository feedbackRepository;
    private final NicknameService nicknameService;

    /** 提交反馈：完成时间与初始状态归一化后落库。 */
    @Override
    public Feedback submitFeedback(Feedback feedback, String username) {
        feedback.setUsername(username);
        if (feedback.getContent() == null || feedback.getContent().trim().isEmpty()) {
            throw new IllegalArgumentException("反馈内容不能为空");
        }

        feedback.setFeedbackTime(LocalDateTime.now());
        feedback.setIsAccepted(null);
        feedback.setAdminComment(null);
        return feedbackRepository.save(feedback);
    }

    /** 我的反馈列表（回填当前昵称）。 */
    @Override
    public List<Feedback> getMyFeedbacks(String username) {
        return fillNickname(feedbackRepository.findByUsernameOrderByFeedbackTimeDesc(username));
    }

    /** 修改自己的反馈内容；返回 false 表示反馈不存在或已被处理。 */
    @Override
    public boolean updateFeedback(Long id, String username, String content) {
        if (content == null || content.trim().isEmpty()) {
            throw new IllegalArgumentException("反馈内容不能为空");
        }

        return feedbackRepository.updateFeedback(id, username, content) > 0;
    }

    /** 删除自己的反馈；返回 false 表示反馈不存在或已被处理。 */
    @Override
    public boolean deleteFeedback(Long id, String username) {
        return feedbackRepository.deleteFeedback(id, username) > 0;
    }

    /** 已采纳的反馈（对用户公开展示）。 */
    @Override
    public List<Feedback> getAcceptedFeedbacks() {
        return fillNickname(feedbackRepository.findByIsAcceptedTrueOrderByFeedbackTimeDesc());
    }

    /** 管理端查看全部反馈。 */
    @Override
    public List<Feedback> getAllFeedbacks() {
        return fillNickname(feedbackRepository.findAllByOrderByFeedbackTimeDesc());
    }

    /** 管理端处理反馈；返回 false 表示反馈不存在或已被处理。 */
    @Override
    public boolean processFeedback(Long id, Boolean isAccepted, String adminComment) {
        if (isAccepted && (adminComment == null || adminComment.trim().isEmpty())) {
            throw new IllegalArgumentException("采纳反馈必须填写留言");
        }

        return feedbackRepository.processFeedback(id, isAccepted, adminComment) > 0;
    }

    /** 管理端删除反馈。 */
    @Override
    public void adminDeleteFeedback(Long id) {
        feedbackRepository.deleteFeedback(id, "admin");
    }

    /** 回填提交人昵称：反馈表只存账户号，昵称按当前值展示，改名后历史反馈也跟着变 */
    private List<Feedback> fillNickname(List<Feedback> feedbacks) {
        if (feedbacks == null) {
            return null;
        }
        for (Feedback feedback : feedbacks) {
            if (feedback != null) {
                feedback.setNickname(nicknameService.of(feedback.getUsername()));
            }
        }
        return feedbacks;
    }
}
