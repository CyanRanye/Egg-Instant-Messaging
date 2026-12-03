package com.im.pivot.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/**
 * 快速入房：客户端只提供房间 ID（15 位），服务端反查房间名后走正常入房流程。
 * 密码在房间设了密码时必填。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class QuickJoinMessage extends BaseMessage {
    private String roomId;
    private String password;

    public QuickJoinMessage() {
        this.type = "QUICK_JOIN";
    }
}
