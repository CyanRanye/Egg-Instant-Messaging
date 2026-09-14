package com.im.pivot.model;

import lombok.Data;

/**
 * 创建房间消息模型
 */
@Data
public class CreateRoomMessage extends BaseMessage {
    private String roomName;
    private String username;

    public CreateRoomMessage() {
        this.type = "CREATE_ROOM";
    }
}
