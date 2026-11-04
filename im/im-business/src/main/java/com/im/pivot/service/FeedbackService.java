package com.im.pivot.service;

import com.im.pivot.entity.Feedback;
import java.util.List;

/**
 * 反馈服务
 */
public interface FeedbackService {
    /** 提交反馈：完成时间与初始状态归一化后落库 */
    Feedback submitFeedback(Feedback feedback, String username);

    /** 我的反馈列表（回填当前昵称） */
    List<Feedback> getMyFeedbacks(String username);

    /** 修改自己的反馈内容；返回 false 表示反馈不存在或已被处理 */
    boolean updateFeedback(Long id, String username, String content);

    /** 删除自己的反馈；返回 false 表示反馈不存在或已被处理 */
    boolean deleteFeedback(Long id, String username);

    /** 已采纳的反馈（对用户公开展示） */
    List<Feedback> getAcceptedFeedbacks();

    /** 管理端查看全部反馈 */
    List<Feedback> getAllFeedbacks();

    /** 管理端处理反馈；返回 false 表示反馈不存在或已被处理 */
    boolean processFeedback(Long id, Boolean isAccepted, String adminComment);

    /** 管理端删除反馈 */
    void adminDeleteFeedback(Long id);
}
