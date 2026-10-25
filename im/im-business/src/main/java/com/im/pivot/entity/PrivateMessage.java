package com.im.pivot.entity;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 私聊消息实体类
 */
@Data
@Entity
@Table(name = "private_messages",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_private_sender_client",
                columnNames = {"sender_id", "client_id"}),
        indexes = {
        @Index(name = "idx_sender_receiver_id", columnList = "sender_id,receiver_id"),
        @Index(name = "idx_receiver_sender_id", columnList = "receiver_id,sender_id"),
        @Index(name = "idx_receiver_id_read", columnList = "receiver_id,is_read"),
        @Index(name = "idx_private_msg_sent_time", columnList = "sent_time")
})
public class PrivateMessage {
    // Phase 2: 由服务端 Snowflake 预生成，不再使用数据库 AUTO_INCREMENT
    // Snowflake 超过 JS Number 安全整数范围，序列化为字符串，避免前端精度丢失
    @JsonSerialize(using = ToStringSerializer.class)
    @Id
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

    /** 客户端消息ID，用于幂等去重 */
    @Column(name = "client_id", length = 64)
    private String clientId;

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
