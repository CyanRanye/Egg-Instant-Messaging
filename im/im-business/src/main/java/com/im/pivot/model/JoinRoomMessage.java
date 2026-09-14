package com.im.pivot.model;

import lombok.Data;

/**
 * 加入房间消息模型
 */
@Data
public class JoinRoomMessage extends BaseMessage {
    private String roomName;
    private String username;

    public JoinRoomMessage() {
        this.type = "JOIN_ROOM";
    }
}
