package com.im.pivot.model;


import lombok.Data;
import java.util.List;

/**
 * 用户加入消息模型
 */
@Data
public class UserJoinMessage extends BaseMessage {
    private String username;
    private List<MemberInfo> users;
    private String owner;

    public UserJoinMessage() {
        this.type = "USER_JOIN";
    }
}
