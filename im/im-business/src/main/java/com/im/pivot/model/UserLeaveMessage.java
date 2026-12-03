package com.im.pivot.model;

import lombok.Data;
import java.util.List;

/**
 * 用户离开消息模型
 */
@Data
public class UserLeaveMessage extends BaseMessage {
    private String username;
    private List<MemberInfo> users;
    private String owner;

    public UserLeaveMessage() {
        this.type = "USER_LEAVE";
    }
}
