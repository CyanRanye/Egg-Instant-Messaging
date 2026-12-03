package com.im.pivot.model;

import lombok.Data;
import java.util.List;

/**
 * 加入成功消息模型
 */
@Data
public class JoinSuccessMessage extends BaseMessage {
    private String roomName;
    /** 房间对外 ID，用于分享/快速入房 */
    private String roomId;
    private String username;
    private List<MemberInfo> users;
    /** 当前房主账户号 */
    private String owner;
    /** 房间是否设了密码（仅布尔标记，不泄露密码本身） */
    private boolean locked;

    public JoinSuccessMessage() {
        this.type = "JOIN_SUCCESS";
    }
}
