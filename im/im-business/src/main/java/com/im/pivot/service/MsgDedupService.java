package com.im.pivot.service;

import java.util.Collection;
import java.util.Set;

/**
 * 私聊消息幂等标记（消费端去重）。
 */
public interface MsgDedupService {
    /**
     * 返回集合中「尚未处理过」的 clientId；已处理过的（重投消息）不在此集合内。
     * Redis 故障时全量放行——宁可极小概率重复，不能因为 Redis 挂了丢消息。
     */
    Set<String> filterProcessed(Collection<String> clientIds);

    /** 落库成功后批量记录完成标记：一条 EVAL 写入整批，避免 pipeline 原生回调的坑 */
    void markProcessed(Collection<String> clientIds);
}
