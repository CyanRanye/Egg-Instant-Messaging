package com.im.pivot.model;

import lombok.Data;

/**
 * 语音就绪消息模型
 */
@Data
public class VoiceReadyMessage extends BaseMessage {
    private String username;
    private boolean ready;

    public VoiceReadyMessage() {
        this.type = "VOICE_READY";
    }
}
