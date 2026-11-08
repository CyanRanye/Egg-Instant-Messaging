package com.im.pivot.service;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 私聊会话未读计数服务（表 {@code conversation_unread}）。
 *
 * <p>未读数若存在 {@code private_messages.is_read} 上，意味着：</p>
 * <ul>
 *   <li>每条消息插入都要多维护一棵二级索引（receiver_id, is_read）；</li>
 *   <li>统计未读要 COUNT(*) 扫消息表；</li>
 *   <li>打开会话清未读要把未读行逐批 UPDATE 回主表（1 万条未读 = 300+ 个事务）。</li>
 * </ul>
 *
 * <p>未读按「会话一行」存放，行数等于会话数而不是消息数：
 * 新消息一次累加，清未读改一行，总未读一次 SUM。</p>
 *
 * <p>这张小表是未读计数的唯一事实源：{@link UnreadCountService} 不维护 Redis 计数缓存，
 * 读写全部直接落在本表，避免双源不一致。</p>
 */
public interface ConversationUnreadService {
    /** 一次未读增量：某接收者在某个会话上新增的未读数 */
    record Delta(Long receiverId, Long senderId, long count) {
    }

    /** 当前用户还有未读的会话列表，按未读数降序 */
    List<Map<String, Object>> listByUsername(String username);

    /** 当前用户总未读 */
    long totalByUsername(String username);

    /**
     * 批量累加未读。同一批里同一会话只会有一条 Delta（调用方已聚合）。
     *
     * <p>整批共用一个事务：500 条消息只产生一次提交，而不是每条一次。</p>
     */
    void incrementBatch(List<Delta> deltas);

    /** 接收者总未读：一次 SUM，走主键前缀 (receiver_id) */
    long totalOf(Long receiverId);

    /**
     * 批量接收者总未读：一条 {@code WHERE receiver_id IN (...) GROUP BY receiver_id}
     * 聚合取回多个接收者的总未读，替代逐个 {@link #totalOf(Long)}。
     *
     * <p>返回 Map 只包含有未读行的接收者；调用方需为缺失的 receiverId 补 0。</p>
     */
    Map<Long, Long> totalsOf(Collection<Long> receiverIds);

    /** 单会话未读：主键点查 */
    long countOf(Long receiverId, Long senderId);

    /** 批量会话未读：一条 IN 查询，替代逐个联系人 COUNT */
    Map<Long, Long> countsOf(Long receiverId, Collection<Long> senderIds);

    /** 清单个会话：只改一行，避免按 30 条一批回写主表 */
    void clearConversation(Long receiverId, Long senderId);

    /**
     * 消息被撤回（物理删除）后，把接收方该会话的未读数减 1，最低减到 0。
     *
     * <p>未读是按会话聚合的计数，没有逐条已读标记，所以无法精确判断"被撤回的这条是否还在未读里"。
     * 实际影响很小：一旦接收方打开过会话，计数已经归零，这里 GREATEST 会保持在 0。</p>
     */
    void decrementConversation(Long receiverId, Long senderId);

    /** 一键已读：只动该接收者的会话行（数量级 = 会话数） */
    void clearAll(Long receiverId);

    /** 还有未读的会话列表，供控制层展示 */
    List<Map<String, Object>> listUnreadConversations(Long receiverId);
}
