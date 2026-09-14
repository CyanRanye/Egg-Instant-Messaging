package com.im.pivot.model;

import lombok.Data;

/**
 * 错误消息模型
 */
@Data
public class ErrorMessage extends BaseMessage {
    private String message;

    public ErrorMessage() {
        this.type = "ERROR";
    }
}
