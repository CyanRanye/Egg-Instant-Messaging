package com.im.pivot.service;

import com.im.pivot.entity.SensitiveWord;
import com.im.pivot.repository.SensitiveWordRepository;
import com.im.pivot.util.AhoCorasickFilter;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 敏感词过滤服务
 * 基于 {@link AhoCorasickFilter}（Aho-Corasick 多模式匹配）对消息文本做敏感词打码。
 * 词表以数据库为唯一事实来源：启动时从 {@code sensitive_words} 加载启用中的词条构建自动机，
 * 管理端变更后由本节点重建 + 通过 Redis 发布订阅通知其它节点重建；
 * 另按 {@code sensitive-word.reload-interval-ms}（默认 5 分钟）周期性对齐，兜底漏收通知的场景。
 * 热路径只读本地内存中的自动机，不查库、不查 Redis。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SensitiveWordService {
    /** 数据库不可用时的兜底词表，避免启动即失去过滤能力 */
    private static final List<String> DEFAULT_WORDS = List.of(
            "赌博", "毒品", "诈骗", "裸聊", "刷单"
    );

    private final SensitiveWordRepository repository;

    /**
     * 当前生效的自动机。重建时整体替换引用，不原地修改：
     * {@code AhoCorasickFilter.build} 是增量追加，原地重建会残留已删除的词，
     * 且并发匹配线程可能读到构建到一半的结构。
     */
    private volatile AhoCorasickFilter filter = buildFilter(DEFAULT_WORDS);
    private volatile int wordCount = DEFAULT_WORDS.size();
    private volatile int wordHash = DEFAULT_WORDS.hashCode();

    /**
     * 启动时加载敏感词
     */
    @PostConstruct
    public void init() {
        reload();
    }

    /**
     * 从数据库重新加载启用中的词表并重建自动机。
     * 加载失败或词表为空时保留当前词表（fail-safe），避免过滤静默失效。
     */
    public synchronized void reload() {
        List<String> words;
        try {
            words = loadEnabledWords();
        } catch (Exception e) {
            log.warn("[敏感词] 从数据库加载词表失败，沿用当前词表（{} 个词）: {}", wordCount, e.getMessage());
            return;
        }
        if (words.isEmpty()) {
            log.warn("[敏感词] 数据库无启用中的敏感词，沿用当前词表（{} 个词）", wordCount);
            return;
        }
        AhoCorasickFilter fresh = buildFilter(words);
        int hash = words.hashCode();
        this.filter = fresh;
        this.wordCount = words.size();
        if (hash != wordHash) {
            this.wordHash = hash;
            log.info("[敏感词] 词表已生效，共 {} 个词", words.size());
        }
    }

    /**
     * 周期性对齐数据库，兜底 Redis 发布订阅丢消息、节点重启错过通知、发布失败的场景。
     */
    @Scheduled(initialDelayString = "${sensitive-word.reload-interval-ms:300000}",
            fixedDelayString = "${sensitive-word.reload-interval-ms:300000}")
    /**
     * 与数据库对账并修正词表
     */
    public void reconcile() {
        reload();
    }

    /**
     * 读取启用中的词条并做归一化（去空白、去重、去空串）。
     */
    private List<String> loadEnabledWords() {
        Set<String> words = new LinkedHashSet<>();
        for (SensitiveWord item : repository.findAllByEnabledTrue()) {
            if (item == null || item.getWord() == null) {
                continue;
            }
            String word = item.getWord().trim();
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        return List.copyOf(words);
    }

    /**
     * 构建 Aho-Corasick 过滤器
     */
    private static AhoCorasickFilter buildFilter(List<String> words) {
        AhoCorasickFilter acFilter = new AhoCorasickFilter();
        acFilter.build(words);
        return acFilter;
    }

    /**
     * 当前生效的词条数量
     */
    public int getWordCount() {
        return wordCount;
    }

    /**
     * 对文本中的敏感词做等长 '*' 打码。
     */
    public String filter(String text) {
        return filter.filter(text);
    }

    /**
     * 判断文本是否包含敏感词。
     */
    public boolean contains(String text) {
        return filter.contains(text);
    }
}
