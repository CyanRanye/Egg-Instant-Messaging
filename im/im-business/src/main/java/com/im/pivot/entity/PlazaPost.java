package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 广场帖子实体
 */
@Entity
@Table(name = "plaza_posts")
@Data
public class PlazaPost {

    /** 可见范围：公开 */
    public static final int VISIBILITY_PUBLIC = 1;
    /** 可见范围：仅限好友 */
    public static final int VISIBILITY_FRIENDS = 2;
    /** 可见范围：私密（仅自己） */
    public static final int VISIBILITY_PRIVATE = 3;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** 账户号：定位键，昵称/头像可改，账户号不可改 */
    @Column(nullable = false, length = 50)
    private String username;

    /** 发布时昵称快照（读取时按账户号回填最新昵称） */
    @Column(length = 50)
    private String nickname;

    /** 发布时头像快照（读取时按账户号回填最新头像） */
    @Column(length = 255)
    private String avatar;

    @Column(columnDefinition = "TEXT")
    private String content;

    /** 图片对象 key，逗号分隔，最多 9 张（如 post/uuid_a.jpg） */
    @Column(columnDefinition = "TEXT")
    private String images;

    /** 语音对象 key，仅 1 条，与图片互斥（如 post/voice_uuid.mp3） */
    @Column(length = 255)
    private String voice;

    /** 语音时长（秒），前端录音时上报 */
    @Column(name = "voice_duration", nullable = false)
    private Integer voiceDuration = 0;

    /** 可见范围：1-公开 2-仅限好友 3-私密 */
    @Column(nullable = false)
    private Integer visibility = VISIBILITY_PUBLIC;

    /** 发布时 IP 属地（如「广东深圳」） */
    @Column(name = "ip_region", length = 64)
    private String ipRegion;

    /** 留言数（冗余计数，避免列表逐条 count） */
    @Column(name = "comment_count", nullable = false)
    private Integer commentCount = 0;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    /** 编辑时间，未编辑过为 null */
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
