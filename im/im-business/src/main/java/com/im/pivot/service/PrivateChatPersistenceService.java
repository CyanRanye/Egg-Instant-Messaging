package com.im.pivot.service;

import com.im.pivot.model.PrivateChatMqMessage;
import java.util.List;

/**
 * 私聊消息批量落库。
 *
 * INSERT IGNORE + 主键 Snowflake + (sender_id, client_id) 唯一索引，保证 MQ 重试/重复发送幂等。
 */
public interface PrivateChatPersistenceService {
    /**
     * @return 与入参顺序一致的更新行数；1=新插入，0=重复消息被 IGNORE
     */
    int[] persistBatch(List<PrivateChatMqMessage> messages);

    /**
     * 按消息 ID 删除持久化消息
     */
    int deleteById(long messageId);
}
