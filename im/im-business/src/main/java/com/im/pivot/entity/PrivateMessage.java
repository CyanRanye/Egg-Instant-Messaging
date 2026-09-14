package com.im.pivot.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 私聊消息实体类
 */
@Data
@Entity
@Table(name = "private_messages", indexes = {
        @Index(name = "idx_sender_receiver_id", columnList = "sender_id,receiver_id"),
        @Index(name = "idx_receiver_sender_id", columnList = "receiver_id,sender_id"),
        @Index(name = "idx_receiver_id_read", columnList = "receiver_id,is_read"),
        @Index(name = "idx_private_msg_sent_time", columnList = "sent_time")
})
public class PrivateMessage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sender_id", nullable = false)
    private Long senderId;

    @Column(name = "receiver_id", nullable = false)
    private Long receiverId;

    @Column(columnDefinition = "TEXT")
    private String content; // 纯文本消息内容

    @Column(name = "tp", length = 255)
    private String tp;

    @Column(name = "sent_time", nullable = false)
    private LocalDateTime sentTime = LocalDateTime.now();

    @Column(name = "is_read", nullable = false)
    private boolean isRead = false;

    public PrivateMessage() {
    }

    // 实用方法
    @Override
    public String toString() {
        return "PrivateMessage{" +
                "id=" + id +
                ", senderId=" + senderId +
                ", receiverId=" + receiverId +
                ", content='" + (content != null ? "[text]" : "null") + '\'' +
                ", tp='" + (tp != null ? "[file-path]" : "null") + '\'' +
                ", sentTime=" + sentTime +
                ", isRead=" + isRead +
                '}';
    }

    public boolean isImageMessage() {
        return tp != null && !tp.isEmpty();
    }

    public boolean isTextMessage() {
        return content != null && !content.isEmpty();
    }

    public String getImageUrl(String baseUrl) {
        return (tp != null) ? baseUrl + "/uploads/" + tp : null;
    }
}
