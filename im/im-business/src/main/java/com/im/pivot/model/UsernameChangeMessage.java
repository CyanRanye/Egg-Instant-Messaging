package com.im.pivot.model;

import lombok.Data;
import java.util.List;

/**
 * 用户名变更消息模型
 */
@Data
public class UsernameChangeMessage extends BaseMessage {
    private String oldUsername;
    private String newUsername;
    private List<String> users;

    public UsernameChangeMessage() {
        this.type = "USERNAME_CHANGE";
    }
}
