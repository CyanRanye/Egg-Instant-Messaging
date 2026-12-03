package com.im.pivot.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/**
 * 加入房间消息模型。
 * username 由服务端从 JWT 握手属性解析，客户端不再自带。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class JoinRoomMessage extends BaseMessage {
    private String roomName;
    /** 房间密码，公开房间可为空 */
    private String password;

    public JoinRoomMessage() {
        this.type = "JOIN_ROOM";
    }
}
