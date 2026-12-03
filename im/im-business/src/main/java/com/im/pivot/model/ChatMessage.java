package com.im.pivot.model;

import lombok.Data;

/**
 * 聊天消息模型
 */
@Data
public class ChatMessage extends BaseMessage {
    private String username;
    /** 展示昵称（实名化后由服务端填充） */
    private String nickname;
    /** 头像文件名（实名化后由服务端填充） */
    private String avatar;
    /** IP 属地（省级），不暴露原始 IP */
    private String ipRegion;
    private String content;
    private long timestamp;

    public ChatMessage() {
        this.type = "SEND_MESSAGE";
    }
}
