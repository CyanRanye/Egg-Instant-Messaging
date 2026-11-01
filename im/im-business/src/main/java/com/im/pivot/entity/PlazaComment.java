package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 广场帖子留言实体
 */
@Entity
@Table(name = "plaza_comments")
@Data
public class PlazaComment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 所属广场帖子 ID */
    @Column(name = "post_id", nullable = false)
    private Long postId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** 留言账户号：定位键 */
    @Column(nullable = false, length = 50)
    private String username;

    /** 留言时昵称快照 */
    @Column(length = 50)
    private String nickname;

    /** 留言时头像快照 */
    @Column(length = 255)
    private String avatar;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String content;

    /** 留言时 IP 属地 */
    @Column(name = "ip_region", length = 64)
    private String ipRegion;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
