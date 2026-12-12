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
    /** 视频消息（仅 mp4） */
    public static final int TYPE_VIDEO = 4;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sender_id", nullable = false)
    private Long senderId;

    @Column(name = "group_id", nullable = false)
    private Long groupId;

    @Column(name = "content", columnDefinition = "TEXT")
    private String content;

    /** 媒体附件路径：图片 chat-images/xxx.jpg，语音 chat-mp3/xxx.mp3，视频 chat-mp4/xxx.mp4（对外 /uploads/{imagePath}） */
    @Column(name = "image_path", length = 255)
    private String imagePath;

    /** 消息类型：1-文本 2-图片 3-语音 4-视频 */
    @Column(name = "msg_type")
    private Integer msgType = TYPE_TEXT;

    /** 语音时长（秒），仅语音消息有效 */
    @Column(name = "voice_duration")
    private Integer voiceDuration;

    /** 前端生成的消息临时ID(群聊场景下与 groupId 组成唯一键,用于消费幂等) */
    @Column(name = "msg_client_id", length = 64)
    private String clientId;

    /** 发送时间：由发送端产生（毫秒精度，落库为 datetime(3)），消费端不再用消费时刻 */
    @Column(name = "sent_time", nullable = false)
    private LocalDateTime sentTime = LocalDateTime.now();

    /**
     * 存量数据兼容：部分图片消息的 msg_type 为默认值 1，只靠 image_path 非空表达类型，
     * 加列后这些行是默认值 1，读取时必须结合路径判断，否则历史图片会被当成空文本。
     */
    public int resolveMsgType() {
        if (msgType != null && msgType != TYPE_TEXT) {
            return msgType;
        }
        if (imagePath == null || imagePath.isBlank()) {
            return TYPE_TEXT;
        }
        if (isVoicePath(imagePath)) {
            return TYPE_VOICE;
        }
        return isVideoPath(imagePath) ? TYPE_VIDEO : TYPE_IMAGE;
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

    /**
     * 群列表最后一条消息的预览文案。
     *
     * <p>媒体消息的 {@code content} 是空串，直接用会让群列表第二行变成空白，
     * 所以这里按类型给出占位文案；文本消息原样返回（截断交给前端）。</p>
     */
    public String getPreviewText() {
        return switch (resolveMsgType()) {
            case TYPE_IMAGE -> "[图片]";
            case TYPE_VOICE -> "[语音]";
            case TYPE_VIDEO -> "[视频]";
            default -> content == null ? "" : content;
        };
    }

    public String getMediaUrl(String baseUrl) {
        return (imagePath != null && !imagePath.isBlank()) ? baseUrl + "/uploads/" + imagePath : null;
    }
}
