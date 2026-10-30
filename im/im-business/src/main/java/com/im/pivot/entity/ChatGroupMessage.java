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
    /** 文本消息 */
    public static final int TYPE_TEXT = 1;
    /** 图片消息 */
    public static final int TYPE_IMAGE = 2;
    /** 语音消息 */
    public static final int TYPE_VOICE = 3;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sender_id", nullable = false)
    private Long senderId;

    @Column(name = "group_id", nullable = false)
    private Long groupId;

    @Column(name = "content", columnDefinition = "TEXT")
    private String content;

    /** 媒体附件路径：图片 chat-images/xxx.jpg，语音 chat-mp3/xxx.mp3（对外 /uploads/{imagePath}） */
    @Column(name = "image_path", length = 255)
    private String imagePath;

    /** 消息类型：1-文本 2-图片 3-语音 */
    @Column(name = "msg_type")
    private Integer msgType = TYPE_TEXT;

    /** 语音时长（秒），仅语音消息有效 */
    @Column(name = "voice_duration")
    private Integer voiceDuration;

    /** 前端生成的消息临时ID(群聊场景下与 groupId 组成唯一键,用于消费幂等) */
    @Column(name = "msg_client_id", length = 64)
    private String clientId;

    @Column(name = "sent_time", nullable = false)
    private LocalDateTime sentTime = LocalDateTime.now();

    /**
     * 存量数据兼容：加列前的图片消息只靠 image_path 非空表达类型，
     * 加列后这些行是默认值 1，读取时必须结合路径判断，否则历史图片会被当成空文本。
     */
    public int resolveMsgType() {
        if (msgType != null && msgType != TYPE_TEXT) {
            return msgType;
        }
        if (imagePath == null || imagePath.isBlank()) {
            return TYPE_TEXT;
        }
        return isVoicePath(imagePath) ? TYPE_VOICE : TYPE_IMAGE;
    }

    public static boolean isVoicePath(String path) {
        if (path == null) {
            return false;
        }
        String lower = path.toLowerCase();
        return lower.endsWith(".mp3") || lower.startsWith("chat-mp3/");
    }

    public boolean isVoiceMessage() {
        return resolveMsgType() == TYPE_VOICE;
    }

    public String getMediaUrl(String baseUrl) {
        return (imagePath != null && !imagePath.isBlank()) ? baseUrl + "/uploads/" + imagePath : null;
    }
}
