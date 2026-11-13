package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 群已开启的 AI 机器人（{@code ql_ai_bot}）。
 *
 * <p>这张表只表达两件事：「哪个群绑了哪个角色」和「群主此刻是否开启」。
 * 是否真正可用还要叠加 {@code ai_role.status}：管理员停用角色后，
 * 全量绑定会被置为 {@code enabled=0}，群主要重新开启时再校验一次角色状态，
 * 避免「管理员已经下线、群主却能单方面复活」。</p>
 *
 * <p>唯一键 {@code (group_id, role_code)} 让「重复添加」天然幂等，
 * 也把位置留给了将来的第二个机器人。</p>
 */
@Data
@Entity
@Table(name = "ql_ai_bot")
public class GroupAiBot {

    /** 群主已开启 */
    public static final int ENABLED = 1;
    /** 未开启：管理员停用角色时批量置为该值 */
    public static final int DISABLED = 0;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "group_id", nullable = false)
    private Long groupId;

    /** 绑定的 {@code ai_role.role_code} */
    @Column(name = "role_code", nullable = false, length = 64)
    private String roleCode;

    @Column(nullable = false)
    private Integer enabled = ENABLED;

    /** 添加人（群主），仅用于排查「谁给群开了机器人」 */
    @Column(name = "added_by", nullable = false, length = 50)
    private String addedBy;

    @Column(name = "added_at", nullable = false)
    private LocalDateTime addedAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    void touch() {
        this.updatedAt = LocalDateTime.now();
    }

    /** 是否处于群主开启状态（不代表角色本身可用） */
    public boolean isEnabled() {
        return Integer.valueOf(ENABLED).equals(enabled);
    }
}
