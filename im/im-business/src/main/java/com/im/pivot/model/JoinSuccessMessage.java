package com.im.pivot.model;

import lombok.Data;
import java.util.List;

/**
 * 加入成功消息模型
 */
@Data
public class JoinSuccessMessage extends BaseMessage {
    private String roomName;
    private String username;
    private List<String> users;

    public JoinSuccessMessage() {
        this.type = "JOIN_SUCCESS";
    }
}
