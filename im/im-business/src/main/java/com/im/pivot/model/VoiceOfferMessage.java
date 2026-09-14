package com.im.pivot.model;

import lombok.Data;

/**
 * 语音报价消息模型
 */
@Data
public class VoiceOfferMessage extends BaseMessage {
    private String username;
    private String targetUserId;
    private RTCSessionDescription offer;

    public VoiceOfferMessage() {
        this.type = "VOICE_OFFER";
    }
}
