package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 群聊实体类
 */
@Data
@Entity
@Table(name = "ql")
public class Group {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "owner", nullable = false, length = 50)
    private String owner;

    @Column(name = "total_members", nullable = false)
    private int totalMembers = 1;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String members;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(length = 500)
    private String description;

    /**
     * 群头像在对象存储中的相对路径（对外访问地址为 /uploads/{avatar}）。
     * 仅群主可上传，未上传时前端回退为群名首字。
     */
    @Column(name = "avatar", length = 255)
    private String avatar;
}