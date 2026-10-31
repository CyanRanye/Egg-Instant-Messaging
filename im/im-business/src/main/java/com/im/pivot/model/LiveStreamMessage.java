package com.im.pivot.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import java.util.List;
import java.util.Map;

/**
 * 直播消息模型
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class LiveStreamMessage {
    private static final ObjectMapper objectMapper = new ObjectMapper();

    private String type;
    private String roomId;
    private String username;
    /** 展示用昵称（账户号仍是 username），前端优先显示它 */
    private String nickname;
    private String message;
    private Object data;
    private String title;
    private String description;
    private String targetUsername;
    private String host;
    private Integer count;
    private Integer viewers;
    private List<Map<String, Object>> rooms;
    private Map<String, Object> sender;
    private Boolean isHost;
    /** SFU 媒体信令字段：前端生成的请求标识（用于响应匹配） */
    private String requestId;
    /** SFU 媒体信令字段：与 type 关联的具体信令参数（透传给 sfu-server） */
    private Object payload;


    public String toJson() {
        try {
            return objectMapper.writeValueAsString(this);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("序列化消息为JSON字符串失败");
        }
    }

    public static LiveStreamMessage fromJson(String json) {
        try {
            return objectMapper.readValue(json, LiveStreamMessage.class);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("反序列化消息失败");
        }
    }
}