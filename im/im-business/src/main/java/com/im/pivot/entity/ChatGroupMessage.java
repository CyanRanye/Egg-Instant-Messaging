package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 群聊消息实体类
 */
@Data
@Entity
@Table(name = "chatql")
public class ChatGroupMessage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sender_id", nullable = false)
    private Long senderId;

    @Column(name = "group_id", nullable = false)
    private Long groupId;

    @Column(name = "content", columnDefinition = "TEXT")
    private String content;

    @Column(name = "image_path", length = 255)
    private String imagePath;

    /** 前端生成的消息临时ID(群聊场景下与 groupId 组成唯一键,用于消费幂等) */
    @Column(name = "msg_client_id", length = 64)
    private String clientId;

    @Column(name = "sent_time", nullable = false)
    private LocalDateTime sentTime = LocalDateTime.now();
}