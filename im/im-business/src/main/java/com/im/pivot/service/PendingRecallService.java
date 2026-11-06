package com.im.pivot.service;

import java.util.Collection;
import java.util.Set;

/**
 * 异步落库下的“先撤回、后落库”竞态兜底。
 *
 * 消息 ACK 后到真正落库之间有一个短暂窗口；如果发送方在这段时间撤回，
 * 撤回先记录到 pending 集合，持久化消费者插入后会检查并删除该行、跳过投递。
 */
public interface PendingRecallService {
    /**
     * 登记待撤回消息
     */
    void mark(long messageId);

    /**
     * 整批判定待撤回：一次 Redis 往返完成整批检查，命中消息同时从 pending 集合移除。
     *
     * <p>消费端一批 500 条消息，逐条 {@code SREM} 会产生 500 次串行往返；
     * 批量化后每批固定一次往返，与消息条数无关。</p>
     *
     * @param messageIds 本批消息 ID
     * @return 命中的消息 ID（即在落库前已被撤回）；Redis 异常时返回空集合，按“未撤回”放行
     */
    Set<Long> filterPending(Collection<Long> messageIds);
}
