package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 群聊加入请求实体类
 */
@Data
@Entity
@Table(name = "sq", indexes = {
        @Index(name = "idx_group_request_applicant", columnList = "applicant"),
        @Index(name = "idx_group_request_group_owner", columnList = "group_owner"),
        @Index(name = "idx_group_request_group_status", columnList = "groupId,status"),
        @Index(name = "idx_group_request_group_applicant", columnList = "groupId,applicant"),
        @Index(name = "idx_group_request_created_at", columnList = "created_at")
})
public class GroupJoinRequest {
    public enum Status {
        PENDING, ACCEPTED, REJECTED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "group_id", nullable = false)
    private Long groupId;

    @Column(name = "group_name", nullable = false, length = 100)
    private String groupName;

    @Column(name = "group_owner", nullable = false, length = 50)
    private String groupOwner;

    @Column(name = "applicant", nullable = false, length = 50)
    private String applicant;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Enumerated(EnumType.STRING)
    private Status status = Status.PENDING;
}