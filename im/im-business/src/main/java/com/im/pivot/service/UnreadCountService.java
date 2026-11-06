package com.im.pivot.service;

import java.util.List;
import java.util.Map;

/**
 * 私聊未读数服务：以 `conversation_unread` 小表为<b>唯一事实源</b>。
 *
 * <p>每会话一行、主键点查，行数随会话数增长而不是消息数，工作集常驻
 * buffer pool——读写性能已经足够，因此不维护 Redis 计数缓存。</p>
 *
 * <p>不保留 Redis 缓存层的理由：缓存值一旦与事实源脱节（存量残留、清零与累加竞态），
 * 红点就会显示脏值——用户看到「未读数 = 对方发来的累计消息数」，
 * 而数据库里明明是 0；且 TTL 过期、清零路径遗漏都要逐处排查。读写全部收敛到
 * 小表后，这类双源不一致从结构上消失。</p>
 */
public interface UnreadCountService {
    /** 单会话未读 +1，返回该接收者的新总未读；落库失败返回 -1 */
    long increment(Long receiverId, Long senderId);

    /**
     * 批量累加未读：小表 UPSERT（事实源），返回每个接收者的最新总未读（小表 SUM）。
     *
     * <p>DB 写失败直接抛出，交给消费端触发 MQ 重试；重投时主表 INSERT IGNORE 返回 0 行，
     * 调用方不会再生成增量，所以不会重复计数。</p>
     */
    Map<Long, Long> incrementBatch(List<ConversationUnreadService.Delta> deltas);

    /** 清单个会话：小表改一行 */
    void clearConversation(Long receiverId, Long senderId);

    /**
     * 消息撤回后调用：接收方该会话未读 -1（最低 0）。
     *
     * <p>撤回只发生在发送后的短时间内，接收方多数还没打开会话；若已打开过，
     * 计数本就是 0，GREATEST 会保持在 0。</p>
     */
    void decrementByRecall(Long receiverId, Long senderId);

    /** 一键已读：小表按接收者批量清零 */
    void clearAll(Long receiverId);

    /**
     * 读取用户总未读（小表 SUM）
     */
    long getTotal(Long receiverId);

    /** 用户上线时读取总未读（小表 SUM）。方法名保持不变，供既有调用方使用 */
    long rebuildTotal(Long receiverId);

    /**
     * 读取单会话未读：直接点查 conversation_unread 小表（无 Redis 缓存层）
     */
    long getConversation(Long receiverId, Long senderId);

    /** 批量读取多个会话的未读数：一条 IN 查询查小表 */
    Map<Long, Long> getConversations(Long receiverId, List<Long> senderIds);
}
