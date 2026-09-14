package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 语音备忘录实体类
 */
@Data
@Entity
@Table(name = "bwl_memo")
public class Memo {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "username", nullable = false)
    private String username;

    @Column(name = "audio_path")
    private String audioPath;

    @Column(name = "content", length = 1000)
    private String content;

    @Column(name = "created_time", nullable = false)
    private LocalDateTime createdTime;
}