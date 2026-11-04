package com.im.pivot.service;

import com.im.pivot.entity.PrivateMessage;

/**
 * 私聊消息服务
 */
public interface PrivateMessageService {
    /**
     * 持久化私聊消息（Snowflake 主键）
     */
    PrivateMessage saveMessage(PrivateMessage message);

    /**
     * 按消息 ID 与发送者删除消息
     */
    int deleteMessageByIdAndSenderId(Long messageId, Long senderId);
}
