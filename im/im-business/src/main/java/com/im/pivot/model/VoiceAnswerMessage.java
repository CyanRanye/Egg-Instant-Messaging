package com.im.pivot.model;

import lombok.Data;

/**
 * 语音回答消息模型
 */
@Data
public class VoiceAnswerMessage extends BaseMessage {
    private String username;
    private String targetUserId;
    private RTCSessionDescription answer;

    public VoiceAnswerMessage() {
        this.type = "VOICE_ANSWER";
    }
}
