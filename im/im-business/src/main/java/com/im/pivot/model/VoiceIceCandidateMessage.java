package com.im.pivot.model;

import lombok.Data;

/**
 * 语音ICE候选消息模型
 */
@Data
public class VoiceIceCandidateMessage extends BaseMessage {
    private String username;
    private String targetUserId;
    private RTCIceCandidate candidate;

    public VoiceIceCandidateMessage() {
        this.type = "VOICE_ICE_CANDIDATE";
    }
}
