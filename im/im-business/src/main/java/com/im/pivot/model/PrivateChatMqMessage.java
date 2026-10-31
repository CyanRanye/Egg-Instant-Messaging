package com.im.pivot.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 私聊消息异步持久化 MQ 载荷。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PrivateChatMqMessage {
    private long id;
    private String clientId;
    private Long senderId;
    private Long receiverId;
    private String sender;
    /** 发送者昵称（展示用）；消费端直接透传给接收方，避免逐条回源查库，为空时前端回退账户号 */
    private String senderNickname;
    private String receiver;
    private String content;
    /** 媒体附件路径：图片 chat-images/…，语音 chat-mp3/…；纯文本为 null */
    private String tp;
    private String sentTime;
    private long sentTimeEpochMillis;
    private String ipRegion;
    /** 消息类型：1-文本 2-图片 3-语音 */
    private Integer msgType;
    /** 语音时长（秒），仅语音消息有值 */
    private Integer voiceDuration;
}
