package com.im.pivot.service;

import com.im.pivot.util.AhoCorasickFilter;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import java.util.List;

/**
 * 敏感词过滤服务
 *
 * 基于 {@link AhoCorasickFilter}（Aho-Corasick 多模式匹配）对消息文本做敏感词打码。
 * 词表 MVP 内置少量示例词，后续可扩展为从配置/DB/文件热加载
 */
@Slf4j
@Service
public class SensitiveWordService {
    private final AhoCorasickFilter filter = new AhoCorasickFilter();

    /** 内置示例词表（占位） */
    private static final List<String> DEFAULT_WORDS = List.of(
            "赌博", "毒品", "诈骗", "裸聊", "刷单"
    );

    @PostConstruct
    public void init() {
        filter.build(DEFAULT_WORDS);
        log.info("敏感词过滤器初始化完成，内置词数量={}", DEFAULT_WORDS.size());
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