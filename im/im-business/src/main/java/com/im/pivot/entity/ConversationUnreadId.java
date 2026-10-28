package com.im.pivot.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.io.Serializable;

/**
 * 私聊会话未读计数的复合主键：(接收者, 发送者)。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ConversationUnreadId implements Serializable {

    private Long receiverId;

    private Long senderId;
}
