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
        @Index(name = "idx_private_msg_sent_time", columnList = "sent_time")
})
public class PrivateMessage {
    /** 文本消息 */
    public static final int TYPE_TEXT = 1;
    /** 图片消息 */
    public static final int TYPE_IMAGE = 2;
    /** 语音消息 */
    public static final int TYPE_VOICE = 3;
    /** 视频消息（仅 mp4） */
    public static final int TYPE_VIDEO = 4;

    // 由服务端 Snowflake 预生成（不使用数据库 AUTO_INCREMENT）
    // Snowflake 超过 JS Number 安全整数范围，序列化为字符串，避免前端精度丢失
    @JsonSerialize(using = ToStringSerializer.class)
    @Id
    private Long id;

    @Column(name = "sender_id", nullable = false)
    private Long senderId;

    @Column(name = "receiver_id", nullable = false)
    private Long receiverId;

    @Column(columnDefinition = "TEXT")
    private String content; // 文本消息内容；图片/语音消息为空串

    /** 媒体附件路径：图片 chat-images/xxx.jpg，语音 chat-mp3/xxx.mp3，视频 chat-mp4/xxx.mp4（对外 /uploads/{tp}） */
    @Column(name = "tp", length = 255)
    private String tp;

    /** 消息类型：1-文本 2-图片 3-语音 4-视频 */
    @Column(name = "msg_type")
    private Integer msgType = TYPE_TEXT;

    /** 语音时长（秒），仅语音消息有效 */
    @Column(name = "voice_duration")
    private Integer voiceDuration;

    @Column(name = "sent_time", nullable = false)
    private LocalDateTime sentTime = LocalDateTime.now();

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
                ", msgType=" + msgType +
                ", content='" + (content != null ? "[text]" : "null") + '\'' +
                ", tp='" + (tp != null ? "[media-path]" : "null") + '\'' +
                ", voiceDuration=" + voiceDuration +
                ", sentTime=" + sentTime +
                '}';
    }

    /**
     * 存量数据兼容：改造前的表没有 msg_type，图片消息只靠 tp 非空表达。
     * 加列后这些行是默认值 1，读取时必须结合 tp 判断，否则历史图片会被当成空文本。
     */
    public int resolveMsgType() {
        if (msgType != null && msgType != TYPE_TEXT) {
            return msgType;
        }
        if (tp == null || tp.isBlank()) {
            return TYPE_TEXT;
        }
        if (isVoicePath(tp)) {
            return TYPE_VOICE;
        }
        return isVideoPath(tp) ? TYPE_VIDEO : TYPE_IMAGE;
    }

    public static boolean isVoicePath(String path) {
        if (path == null) {
            return false;
        }
        String lower = path.toLowerCase();
        return lower.endsWith(".mp3") || lower.startsWith("chat-mp3/");
    }

    /** 视频只认 mp4，路径前缀与上传通道保持一致 */
    public static boolean isVideoPath(String path) {
        if (path == null) {
            return false;
        }
        String lower = path.toLowerCase();
        return lower.endsWith(".mp4") || lower.startsWith("chat-mp4/");
    }

    public boolean isVoiceMessage() {
        return resolveMsgType() == TYPE_VOICE;
    }

    public boolean isVideoMessage() {
        return resolveMsgType() == TYPE_VIDEO;
    }

    public boolean isImageMessage() {
        return resolveMsgType() == TYPE_IMAGE;
    }

    public boolean isTextMessage() {
        return resolveMsgType() == TYPE_TEXT && content != null && !content.isEmpty();
    }

    public String getMediaUrl(String baseUrl) {
        return (tp != null && !tp.isBlank()) ? baseUrl + "/uploads/" + tp : null;
    }

    public String getImageUrl(String baseUrl) {
        return isImageMessage() ? getMediaUrl(baseUrl) : null;
    }
}
