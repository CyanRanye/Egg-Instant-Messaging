package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 用户举报实体类
 */
@Data
@Entity
@Table(name = "user_report")
public class UserReport {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reporter_username", nullable = false)
    private String reporterUsername;

    @Column(name = "reported_user_id", nullable = false)
    private Long reportedUserId;

    @Column(name = "report_time", nullable = false)
    private LocalDateTime reportTime;

    @Column(name = "report_reason", nullable = false, length = 500)
    private String reportReason;

    @Column(name = "approver")
    private String approver;

    @Column(name = "approval_status")
    private String approvalStatus = "处理中";

    @Column(name = "punishment")
    private String punishment;

    @Column(name = "rejection_reason", length = 500)
    private String rejectionReason;

    /**
     * 被举报人账户号（仅用于展示，不落库）。
     * 表里只有 reported_user_id，列表接口按 id 反查后回填，管理端可直接展示。
     */
    @Transient
    private String reportedUsername;

    /**
     * 举报人昵称（仅用于展示，不落库）。列表接口回填，前端优先显示它。
     */
    @Transient
    private String reporterNickname;

    /**
     * 被举报人昵称（仅用于展示，不落库）。列表接口回填，前端优先显示它。
     */
    @Transient
    private String reportedNickname;
}
