package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 用户反馈实体类
 */
@Data
@Entity
@Table(name = "user_feedback")
public class Feedback {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "username", nullable = false)
    private String username;

    @Column(name = "feedback_time", nullable = false)
    private LocalDateTime feedbackTime;

    @Column(name = "content", nullable = false, length = 1000)
    private String content;

    @Column(name = "is_accepted")
    private Boolean isAccepted;

    @Column(name = "admin_comment", length = 1000)
    private String adminComment;

    /**
     * 提交人昵称（仅用于展示，不落库）。列表接口回填，前端优先显示它。
     */
    @Transient
    private String nickname;
}