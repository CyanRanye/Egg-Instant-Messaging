package com.im.pivot.model;

import lombok.Data;

/**
 * 房间信息模型
 */
@Data
public class RoomInfo {
    private String name;
    private int userCount;
    private int heat;

    public RoomInfo(String name, int userCount, int heat) {
        this.name = name;
        this.userCount = userCount;
        this.heat = heat;
    }
}
