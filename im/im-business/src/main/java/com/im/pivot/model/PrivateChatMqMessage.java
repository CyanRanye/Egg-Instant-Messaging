package com.im.pivot.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 私聊消息异步持久化 MQ 载荷。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PrivateChatMqMessage {
    private long id;
    private String clientId;
    private Long senderId;
    private Long receiverId;
    private String sender;
    private String receiver;
    private String content;
    private String tp;
    private String sentTime;
    private long sentTimeEpochMillis;
    private String ipRegion;
}
