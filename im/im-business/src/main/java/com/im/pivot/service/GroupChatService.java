package com.im.pivot.service;

import com.im.common.result.PageResult;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 群聊消息查询服务：会话摘要、历史消息（分页 / 上拉 / 下拉）与总数。
 */
public interface GroupChatService {
    /**
     * 获取用户群聊列表摘要（分页）
     *
     * @param page    页码，从 1 开始
     * @param size    每页条数
     * @param keyword 群名关键字，可为空
     */
    PageResult<Map<String, Object>> getGroupChatSummary(String username, int page, int size, String keyword);

    /**
     * 分页获取群聊历史消息（最新的在前）
     */
    Map<String, Object> getGroupChatHistory(String username, Long groupId, int page, int size);

    /**
     * 获取更早的消息记录（上拉加载）
     */
    Map<String, Object> getOlderMessages(String username, Long groupId, LocalDateTime beforeTime,
                                                  Long lastDisplayedId, int size);

    /**
     * 获取增量消息（下拉刷新）
     */
    Map<String, Object> getNewerMessages(String username, Long groupId, LocalDateTime afterTime);

    /**
     * 获取群聊消息总数
     */
    Map<String, Object> getCount(String username, Long groupId);
}
