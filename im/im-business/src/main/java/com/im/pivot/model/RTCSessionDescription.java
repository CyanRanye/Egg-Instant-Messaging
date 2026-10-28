package com.im.pivot.model;

import lombok.Data;

/**
 * WebRTC 会话描述（SDP）。作为 {@link VoiceOfferMessage} / {@link VoiceAnswerMessage}
 * 的字段类型会被 Jackson 序列化，因此必须是 public，否则跨包反射访问受限。
 */
@Data
public class RTCSessionDescription {
    /** "offer" 或 "answer" */
    private String type;
    private String sdp;
}
