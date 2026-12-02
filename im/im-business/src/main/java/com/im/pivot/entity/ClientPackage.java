package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 客户端安装包。
 *
 * <p>按渠道区分桌面端（PC）与移动端（APP），每个渠道可保留多个历史版本。
 * 对象文件存放于对象存储的 {@code exe/} 或 {@code apk/} 目录。</p>
 */
@Data
@Entity
@Table(name = "client_package")
public class ClientPackage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** PC / APP */
    @Column(name = "channel", nullable = false, length = 8)
    private String channel;

    /** 版本号，如 7.26.12.2 / 1.0.0 */
    @Column(name = "version", nullable = false, length = 32)
    private String version;

    /** 展示用文件名 */
    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    /** 对象存储 key：exe/xxx.exe 或 apk/xxx.apk */
    @Column(name = "object_key", nullable = false, length = 512)
    private String objectKey;

    @Column(name = "file_size", nullable = false)
    private Long fileSize = 0L;

    /** 版本说明 */
    @Column(name = "notes", length = 512)
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
