package com.im.pivot.model;

import lombok.Data;

/**
 * 更改用户名消息
 */
@Data
public class ChangeUsernameMessage extends BaseMessage {
    private String newUsername;

    public ChangeUsernameMessage() {
        this.type = "CHANGE_USERNAME";
    }
}
