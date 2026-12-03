package com.im.pivot.model;

import lombok.Data;

/**
 * 房主操作消息（踢人 / 改密 / 解散）。
 * 操作者身份由服务端从 JWT 握手属性解析并校验房主权限，客户端不能指定。
 */
@Data
public class OwnerActionMessage extends BaseMessage {
    /** 操作类型：kick / change_password / dissolve */
    private String action;
    /** 被踢用户的账户号（仅 kick 使用） */
    private String targetUsername;
    /** 新密码（仅 CHANGE_PASSWORD 使用，空串表示取消密码） */
    private String password;

    public OwnerActionMessage() {
        this.type = "OWNER_ACTION";
    }
}
