package com.im.pivot.model;

import lombok.Data;
import java.util.List;

/**
 * 房间列表消息模型
 */
@Data
public class RoomListMessage extends BaseMessage {
    private List<RoomInfo> rooms;

    public RoomListMessage() {
        this.type = "ROOM_LIST";
    }
}
