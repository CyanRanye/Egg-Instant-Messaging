package com.im.pivot.service;

import com.im.pivot.util.AhoCorasickFilter;

/**
 * 敏感词过滤服务
 * 基于 {@link AhoCorasickFilter}（Aho-Corasick 多模式匹配）对消息文本做敏感词打码。
 * 词表以数据库为唯一事实来源：启动时从 {@code sensitive_words} 加载启用中的词条构建自动机，
 * 管理端变更后由本节点重建 + 通过 Redis 发布订阅通知其它节点重建；
 * 另按 {@code sensitive-word.reload-interval-ms}（默认 5 分钟）周期性对齐，兜底漏收通知的场景。
 * 热路径只读本地内存中的自动机，不查库、不查 Redis。
 */
public interface SensitiveWordService {
    /**
     * 启动时加载敏感词
     */
    void init();

    /**
     * 从数据库重新加载启用中的词表并重建自动机。
     * 加载失败或词表为空时保留当前词表（fail-safe），避免过滤静默失效。
     */
    void reload();

    /**
     * 与数据库对账并修正词表
     */
    void reconcile();

    /**
     * 当前生效的词条数量
     */
    int getWordCount();

    /**
     * 对文本中的敏感词做等长 '*' 打码。
     */
    String filter(String text);

    /**
     * 判断文本是否包含敏感词。
     */
    boolean contains(String text);
}
