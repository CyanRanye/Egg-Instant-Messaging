package com.im.pivot.model;

import lombok.Data;

/**
 * 聊天消息模型
 */
@Data
public class ChatMessage extends BaseMessage {
    private String username;
    private String content;
    private long timestamp;

    public ChatMessage() {
        this.type = "SEND_MESSAGE";
    }
}
