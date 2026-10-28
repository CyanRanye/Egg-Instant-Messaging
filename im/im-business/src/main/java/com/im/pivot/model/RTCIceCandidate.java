package com.im.pivot.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/**
 * WebRTC ICE 候选。浏览器侧字段比这里多，反序列化时忽略未知字段。
 *
 * <p>{@code @JsonIgnoreProperties} 必须标在类上才生效；此前它标在构造器上，
 * Jackson 不解析构造器上的该注解，等于没有忽略未知字段。</p>
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class RTCIceCandidate {
    private String candidate;
    private String sdpMid;
    private Integer sdpMLineIndex;
    private String usernameFragment;
}
