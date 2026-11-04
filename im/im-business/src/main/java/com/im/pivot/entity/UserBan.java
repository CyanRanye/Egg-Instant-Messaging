package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 用户封禁记录。
 */
@Data
@Entity
@Table(name = "user_ban")
public class UserBan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 被封禁用户 ID，关联 users.id */
    @Column(name = "user_id", nullable = false, unique = true)
    private Long userId;

    /** 封禁时的用户昵称快照 */
    @Column(name = "nickname", length = 50)
    private String nickname;

    /** 封禁原因 */
    @Column(name = "ban_reason", nullable = false, length = 500)
    private String banReason;

    /** 封禁到期时间，到达该时间后自动解封 */
    @Column(name = "ban_expire_time", nullable = false)
    private LocalDateTime banExpireTime;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
