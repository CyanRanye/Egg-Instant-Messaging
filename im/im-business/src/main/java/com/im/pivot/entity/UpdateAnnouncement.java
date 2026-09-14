package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * EC社区更新公告实体
 * 管理端可增删改查，EC社区端仅分页查看
 */
@Data
@Entity
@Table(name = "ec_update_announcements")
public class UpdateAnnouncement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 公告标题 */
    @Column(name = "title", nullable = false, length = 200)
    private String title;

    /** 公告内容 */
    @Column(name = "content", columnDefinition = "text")
    private String content;

    /** 类别: FEATURE / BUGFIX / IMPROVEMENT */
    @Column(name = "category", length = 50)
    private String category;

    /** 关联版本号 */
    @Column(name = "version", length = 50)
    private String version;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
