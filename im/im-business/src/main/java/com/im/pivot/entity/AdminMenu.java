package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 控制台菜单，同时是接口权限定义。
 *
 * <p>菜单为扁平结构：{@code menuCode} 对应前端 {@code navItems.key}，
 * {@code permCode} 用于后端接口鉴权。两者分开是为了让前端组件改名与后端授权解耦。</p>
 */
@Data
@Entity
@Table(name = "admin_menu")
public class AdminMenu {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "menu_code", nullable = false, unique = true, length = 64)
    private String menuCode;

    @Column(name = "menu_name", nullable = false, length = 64)
    private String menuName;

    @Column(name = "perm_code", nullable = false, unique = true, length = 64)
    private String permCode;

    @Column(name = "icon", length = 64)
    private String icon;

    @Column(name = "sort", nullable = false)
    private Integer sort = 0;

    /** 1-启用（在侧边栏显示）0-停用（不显示） */
    @Column(name = "status", nullable = false)
    private Integer status = 1;

    /** 仅超管可见：不参与普通管理员授权 */
    @Column(name = "super_only", nullable = false)
    private Boolean superOnly = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    public boolean isEnabled() {
        return status != null && status == 1;
    }
}
