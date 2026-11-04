package com.im.pivot.service;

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

    /** 返回 true 表示该消息在落库前已被撤回 */
    boolean consumeIfPending(long messageId);
}
