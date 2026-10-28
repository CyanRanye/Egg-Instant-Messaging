package com.im.pivot.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 私聊未读数服务：以 `conversation_unread` 小表为<b>唯一事实源</b>。
 *
 * <p>每会话一行、主键点查，行数随会话数增长而不是消息数，工作集常驻
 * buffer pool——读写性能已经足够，不再维护 Redis 计数缓存。</p>
 *
 * <p>此前存在 Redis 缓存层（total / conv 两个计数器），实践暴露出两个问题：
 * ① 缓存值一旦与事实源脱节（历史版本残留、清零与累加竞态），红点就会显示
 * 脏值——用户看到「未读数 = 对方发来的累计消息数」，而数据库里明明是 0；
 * ② TTL 过期、清零路径遗漏都要逐处排查。读写全部收敛到小表后，这类
 * 双源不一致从结构上消失。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UnreadCountService {

    private final ConversationUnreadService conversationUnreadService;

    // ==================== 写 ====================

    /** 单会话未读 +1，返回该接收者的新总未读；落库失败返回 -1 */
    public long increment(Long receiverId, Long senderId) {
        if (receiverId == null || senderId == null) {
            return -1;
        }
        Map<Long, Long> totals = incrementBatch(
                List.of(new ConversationUnreadService.Delta(receiverId, senderId, 1)));
        Long total = totals.get(receiverId);
        return total == null ? -1 : total;
    }

    /**
     * 批量累加未读：小表 UPSERT（事实源），返回每个接收者的最新总未读（小表 SUM）。
     *
     * <p>DB 写失败直接抛出，交给消费端触发 MQ 重试；重投时主表 INSERT IGNORE 返回 0 行，
     * 调用方不会再生成增量，所以不会重复计数。</p>
     */
    public Map<Long, Long> incrementBatch(List<ConversationUnreadService.Delta> deltas) {
        Map<Long, Long> totals = new HashMap<>();
        if (deltas == null || deltas.isEmpty()) {
            return totals;
        }
        try {
            conversationUnreadService.incrementBatch(deltas);
        } catch (Exception e) {
            throw new IllegalStateException("未读计数落库失败, size=" + deltas.size(), e);
        }
        for (ConversationUnreadService.Delta delta : deltas) {
            if (!totals.containsKey(delta.receiverId())) {
                totals.put(delta.receiverId(), conversationUnreadService.totalOf(delta.receiverId()));
            }
        }
        return totals;
    }

    /** 清单个会话：小表改一行 */
    public void clearConversation(Long receiverId, Long senderId) {
        if (receiverId == null || senderId == null) {
            return;
        }
        try {
            conversationUnreadService.clearConversation(receiverId, senderId);
        } catch (Exception e) {
            log.warn("清除会话未读失败: receiver={}, sender={}, error={}", receiverId, senderId, e.getMessage());
        }
    }

    /**
     * 消息撤回后调用：接收方该会话未读 -1（最低 0）。
     *
     * <p>撤回只发生在发送后的短时间内，接收方多数还没打开会话；若已打开过，
     * 计数本就是 0，GREATEST 会保持在 0。</p>
     */
    public void decrementByRecall(Long receiverId, Long senderId) {
        if (receiverId == null || senderId == null) {
            return;
        }
        try {
            conversationUnreadService.decrementConversation(receiverId, senderId);
        } catch (Exception e) {
            log.warn("撤回扣减未读失败: receiver={}, sender={}, error={}",
                    receiverId, senderId, e.getMessage());
        }
    }

    /** 一键已读：小表按接收者批量清零 */
    public void clearAll(Long receiverId) {
        if (receiverId == null) {
            return;
        }
        try {
            conversationUnreadService.clearAll(receiverId);
        } catch (Exception e) {
            log.warn("清空未读失败: receiver={}, error={}", receiverId, e.getMessage());
        }
    }

    // ==================== 读 ====================

    public long getTotal(Long receiverId) {
        if (receiverId == null) {
            return 0;
        }
        return conversationUnreadService.totalOf(receiverId);
    }

    /** 用户上线时读取总未读（小表 SUM）。保留方法名以兼容既有调用方 */
    public long rebuildTotal(Long receiverId) {
        return getTotal(receiverId);
    }

    public long getConversation(Long receiverId, Long senderId) {
        if (receiverId == null || senderId == null) {
            return 0;
        }
        return conversationUnreadService.countOf(receiverId, senderId);
    }

    /** 批量读取多个会话的未读数：一条 IN 查询查小表 */
    public Map<Long, Long> getConversations(Long receiverId, List<Long> senderIds) {
        Map<Long, Long> result = new HashMap<>();
        if (receiverId == null || senderIds == null || senderIds.isEmpty()) {
            return result;
        }
        Map<Long, Long> fromDb = conversationUnreadService.countsOf(receiverId, senderIds);
        for (Long senderId : senderIds) {
            Long count = fromDb.get(senderId);
            result.put(senderId, count == null ? 0L : Math.max(0, count));
        }
        return result;
    }
}
