package com.im.pivot.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/**
 * 创建房间消息模型。
 * username 由服务端从 JWT 握手属性解析，客户端不再自带。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreateRoomMessage extends BaseMessage {
    private String roomName;
    /** 房间密码，可为空（公开房间） */
    private String password;

    public CreateRoomMessage() {
        this.type = "CREATE_ROOM";
    }
}
