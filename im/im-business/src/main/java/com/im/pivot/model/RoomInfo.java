package com.im.pivot.model;

import lombok.Data;

/**
 * 房间信息模型（房间列表项）
 */
@Data
public class RoomInfo {
    private String name;
    /** 房间对外 ID（15 位字母数字），用于快速入房 */
    private String roomId;
    private int userCount;
    /** 房主昵称，房间列表直接展示；不回传账户号 */
    private String ownerNickname;
    /** 是否设了密码，仅布尔标记，不泄露密码本身 */
    private boolean locked;

    public RoomInfo(String name, String roomId, int userCount, String ownerNickname, boolean locked) {
        this.name = name;
        this.roomId = roomId;
        this.userCount = userCount;
        this.ownerNickname = ownerNickname;
        this.locked = locked;
    }
}
