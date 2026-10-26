package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 敏感词实体类
 * 词表以 MySQL 为唯一事实来源，各业务节点启动时加载到本地 Trie，
 * 变更后经 Redis 发布订阅通知全部节点重建，无需重启。
 */
@Data
@Entity
@Table(name = "sensitive_words")
public class SensitiveWord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 敏感词原文（按字符级匹配，不区分大小写由词表自身决定） */
    @Column(nullable = false, unique = true, length = 64)
    private String word;

    /** 是否启用；停用后保留词条但从匹配词表中剔除 */
    @Column(nullable = false)
    private Boolean enabled = Boolean.TRUE;

    @Column(length = 255)
    private String remark;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();
}
