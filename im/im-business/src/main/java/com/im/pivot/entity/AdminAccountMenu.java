package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理员菜单授权。一条记录表示"某管理员可见某菜单"。
 *
 * <p>超管不落这张表：读取时直接给全量菜单，避免出现"超管漏授权导致自己进不去"。</p>
 */
@Data
@Entity
@Table(name = "admin_user_menu")
public class AdminAccountMenu {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "admin_user_id", nullable = false)
    private Long adminUserId;

    @Column(name = "menu_id", nullable = false)
    private Long menuId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
