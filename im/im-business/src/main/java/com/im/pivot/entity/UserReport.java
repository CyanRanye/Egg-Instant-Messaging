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

    /**
     * 证据图片相对路径（对象存储 key，如 report/img_xxx.jpg），对外地址为 /uploads/report/...
     */
    @Column(name = "evidence_path", length = 500)
    private String evidencePath;

    @Column(name = "approver")
    private String approver;

    @Column(name = "approval_status")
    private String approvalStatus = "处理中";

    @Column(name = "punishment")
    private String punishment;

    /**
     * 该举报处理为封禁时的封禁到期时间快照，供用户侧举报记录展示。
     * 与 user_ban 表解耦，封禁到期清理后仍可看到本次举报的封禁时间。
     */
    @Column(name = "ban_expire_time")
    private LocalDateTime banExpireTime;

    @Column(name = "rejection_reason", length = 500)
    private String rejectionReason;

    /**
     * 被举报人账户号：落库快照，表字段 reported_username 非空。
     * 创建举报时由被举报用户真实数据回填，避免客户端伪造昵称/账户号。
     */
    @Column(name = "reported_username", nullable = false, length = 255)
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
