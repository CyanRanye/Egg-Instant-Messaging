package com.im.pivot.service;

import java.util.List;
import java.util.function.Consumer;

/**
 * 匿名匹配服务（全局跨节点）。
 *
 * <p>所有状态都在 Redis，多个业务节点共用同一份数据：</p>
 * <ul>
 *   <li>{@code im:anonymous:match:pool}：匹配池（Hash），只放当前参与匹配的用户；</li>
 *   <li>{@code im:anonymous:match:queue}：排队队列（ZSet，score 为全局入队序号）；</li>
 *   <li>{@code im:anonymous:match:queue:meta}：排队用户元数据；</li>
 *   <li>{@code im:anonymous:match:pair:* }：匹配关系，TTL 略长于 3 分钟聊天；</li>
 *   <li>{@code im:anonymous:match:alive:* }：连接存活标记，节点每 10 秒续期；</li>
 *   <li>{@code im:anonymous:match:state}：池人数、最近变化时间、最近扫描时间。</li>
 * </ul>
 *
 * <p>准入规则：新用户先进入排队队列，再由队列按 FIFO 补进匹配池，直到容量上限。
 * 池内匹配、池内超时、池人数连续 1 分钟不变都会触发扫描；排队队列进出不触发扫描。</p>
 */
public interface MatchService {
    /** 匹配关系（Redis 中的 JSON） */
    record PairEntry(String partnerId, String partnerNodeId, String region) {
    }

    /** 扫描出的匹配对 */
    record ScanPair(String aId, String aRegion, String aNodeId,
                           String bId, String bRegion, String bNodeId) {
    }

    /** 扫描结果 */
    record ScanOutcome(List<ScanPair> pairs, List<String> expired) {
    }

    /** 排队状态 */
    enum QueueState {
        QUEUED, POOL, MATCHED, ABSENT
    }

    /** 状态查询结果；ahead 为排队时前方人数（0 基排名） */
    record QueueStatus(QueueState state, int ahead) {
    }

    /** 入队结果 */
    record EnqueueResult(boolean queueFull, QueueStatus status) {
    }

    /**
     * 启动后台任务。
     *
     * <p>匿名匹配相关 Redis 键的启动清理统一由 {@code RedisCacheCleaner} 控制，
     * 本服务不单独清理，避免与全局缓存清理开关重复。</p>
     */
    void init();

    /**
     * 扫描结果回调，由匿名聊天 Handler 注册，用于下发 MATCHED / MATCH_TIMEOUT。
     */
    void setScanResultConsumer(Consumer<ScanOutcome> consumer);

    /**
     * 登记本节点连接（用于存活续期）。
     */
    void trackLocal(String userId);

    /**
     * 注销本节点连接。
     */
    void untrackLocal(String userId);

    /**
     * 删除存活标记，避免断开后短时间内仍被当成在线。
     */
    void removeAlive(String userId);

    /**
     * 新用户准入：入队 → 队列补池 → 返回当前状态。
     * 队列满时返回 {@code queueFull=true}，不做任何匹配动作。
     */
    EnqueueResult enqueueAndStatus(String userId, String region, String expectRegion);

    /**
     * 池内用户退出/断开：移除池或队列；从池移除时补位并触发扫描。
     */
    void leaveAndMaintain(String userId);

    /**
     * 查询当前状态。排队状态下 ahead 为 0 基排名（前方还有多少人）。
     * Redis 异常时返回 null，调用方不应据此判定用户已退出。
     */
    QueueStatus queueStatus(String userId);

    /**
     * 查询当前匹配关系（跨节点读取 Redis）。
     */
    PairEntry getPair(String userId);

    /**
     * 查询当前匹配对象 ID。
     */
    String getMatchedUser(String userId);

    /**
     * 断开匹配并删除双方关系。
     */
    void disconnectUser(String userId);

    /**
     * 关闭后台线程。
     */
    void shutdown();
}
