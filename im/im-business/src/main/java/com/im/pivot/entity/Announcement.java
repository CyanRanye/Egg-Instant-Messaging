package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 平台公告实体
 */
@Entity
@Table(name = "platform_announcement")
@Data
public class Announcement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 公告标签，如「系统」「活动」「更新」 */
    @Column(nullable = false, length = 64)
    private String tag;

    /** 公告名称 */
    @Column(nullable = false, length = 200)
    private String title;

    /** 公告内容 */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    /** 发布时间 */
    @Column(name = "publish_time", nullable = false, updatable = false)
    private LocalDateTime publishTime = LocalDateTime.now();

    /** 发布人（管理员账户号，发布时快照） */
    @Column(nullable = false, length = 64)
    private String publisher;

    /** 最后修改时间，未修改过为 null */
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
