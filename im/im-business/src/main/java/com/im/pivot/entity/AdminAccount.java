package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 控制台管理员身份。
 *
 * <p>与 {@link User} 一对一：登录仍用 users 的账号密码，本表只承载"是否管理员、是否超管、是否启用"。
 * 权限判定以本表的 {@code isSuper} 为唯一依据。</p>
 */
@Data
@Entity
@Table(name = "admin_user")
public class AdminAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 关联 users.id */
    @Column(name = "user_id", nullable = false, unique = true)
    private Long userId;

    /** 超级管理员：拥有全部菜单，不受授权表约束 */
    @Column(name = "is_super", nullable = false)
    private Boolean isSuper = false;

    /** 1-启用 0-停用 */
    @Column(name = "status", nullable = false)
    private Integer status = 1;

    @Column(name = "remark", length = 255)
    private String remark;

    /** 创建人 admin_user.id，首个超管由系统创建，为空 */
    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    public boolean isEnabled() {
        return status != null && status == 1;
    }
}
