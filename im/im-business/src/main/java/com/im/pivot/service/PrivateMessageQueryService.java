package com.im.pivot.service;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 私聊消息查询服务：历史消息、未读计数、会话摘要。
 *
 * <p>与 {@link PrivateMessageService}（负责落库/撤回）区分：这里只读，不写主表。</p>
 */
public interface PrivateMessageQueryService {
    /**
     * 获取与指定联系人的聊天历史（分页）
     */
    Map<String, Object> getChatHistory(String username, Long contactId, int page, int size);

    /**
     * 获取更早的历史消息（上拉加载）
     */
    Map<String, Object> getOlderMessages(String username, Long contactId, LocalDateTime beforeTime,
                                 Long lastDisplayedId, int size);

    /**
     * 获取增量消息（下拉刷新）
     */
    List<Map<String, Object>> getNewerMessages(String username, Long contactId, LocalDateTime afterTime);

    /**
     * 获取对话消息总数
     */
    Map<String, Object> getConversationCount(String username, Long contactId);

    /**
     * 获取未读消息计数（按联系人，返回 keyed by 用户名，前端直接使用）
     */
    Map<String, Long> getUnreadCounts(String username);

    /**
     * 标记与某个联系人的会话未读清零：只改 conversation_unread 一行，
     * 避免按 30 条一批回写主表（1 万条未读要 300+ 个事务）；没有 Redis 缓存需要清理。
     */
    Map<String, Object> markAllAsRead(String username, Long contactId);

    /**
     * 会话摘要批量接口：每个联系人返回最后一条消息
     * 会话列表的 lastMessage 预览由此填充
     */
    Map<String, Map<String, Object>> conversationSummaries(String username);

    /**
     * 一键已读：当前用户所有会话的未读清零
     */
    Map<String, Object> markAllRead(String username);
}
