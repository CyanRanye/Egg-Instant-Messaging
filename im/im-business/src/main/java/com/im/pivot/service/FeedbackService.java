package com.im.pivot.service;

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
public class FeedbackService {
    private final FeedbackRepository feedbackRepository;

    public Feedback createFeedback(Feedback feedback) {
        if (feedback.getContent() == null || feedback.getContent().trim().isEmpty()) {
            throw new IllegalArgumentException("反馈内容不能为空");
        }

        feedback.setFeedbackTime(LocalDateTime.now());
        feedback.setIsAccepted(null);
        feedback.setAdminComment(null);
        return feedbackRepository.save(feedback);
    }

    public List<Feedback> getFeedbacksByUser(String username) {
        return feedbackRepository.findByUsernameOrderByFeedbackTimeDesc(username);
    }

    public boolean updateFeedback(Long id, String username, String content) {
        if (content == null || content.trim().isEmpty()) {
            throw new IllegalArgumentException("反馈内容不能为空");
        }

        int updated = feedbackRepository.updateFeedback(id, username, content);
        return updated > 0;
    }

    public boolean deleteFeedback(Long id, String username) {
        int deleted = feedbackRepository.deleteFeedback(id, username);
        return deleted > 0;
    }

    public List<Feedback> getAllFeedbacks() {
        return feedbackRepository.findAllByOrderByFeedbackTimeDesc();
    }

    public boolean processFeedback(Long id, Boolean isAccepted, String adminComment) {
        if (isAccepted && (adminComment == null || adminComment.trim().isEmpty())) {
            throw new IllegalArgumentException("采纳反馈必须填写留言");
        }

        int updated = feedbackRepository.processFeedback(id, isAccepted, adminComment);
        return updated > 0;
    }
    public List<Feedback> getAcceptedFeedbacks() {
        return feedbackRepository.findByIsAcceptedTrueOrderByFeedbackTimeDesc();
    }
}