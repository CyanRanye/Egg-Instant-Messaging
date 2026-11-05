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

    /**
     * 客户端生成的幂等标识（乐观渲染用）。
     * 前端发送时带上，服务端在 chat_ack 与 danmaku_batch 中回传，
     * 前端据此把「本地先插入的占位消息」替换成服务端结果，避免重复渲染。
     */
    private String clientId;

    /**
     * 服务端分配的房间内单调序号。
     * 弹幕被采样丢弃时会出现跳号，前端可用它去重 / 判断是否漏帧。
     */
    private Long seq;

    /** chat_ack 结果：true = 进入本窗口聊天帧（他人可见），false = 被洪峰采样丢弃（只有自己看得到） */
    private Boolean accepted;

    /**
     * 是否接收弹幕（飘屏）通道。
     * join_room 时带上以恢复用户偏好；set_danmaku 时下发切换指令；
     * joined_room / danmaku_state 中回传当前状态。
     */
    private Boolean danmakuEnabled;

    /** danmaku_batch / chat_batch 帧内载荷：一次合批下发的多条消息，每项是一条用户发言 */
    private List<LiveStreamMessage> items;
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