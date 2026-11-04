package com.im.pivot.service;

import com.im.pivot.service.impl.SensitiveWordServiceImpl;

import com.im.pivot.entity.SensitiveWord;
import com.im.pivot.repository.SensitiveWordRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 敏感词词表加载 / 热重建 / 兜底逻辑单测（不依赖 Spring 容器与数据库）
 */
class SensitiveWordServiceTest {

    private SensitiveWordRepository repository;
    private SensitiveWordService service;

    @BeforeEach
    void setUp() {
        repository = mock(SensitiveWordRepository.class);
        service = new SensitiveWordServiceImpl(repository);
    }

    @Test
    void initLoadsEnabledWordsFromDatabase() {
        when(repository.findAllByEnabledTrue()).thenReturn(List.of(word("内测词")));

        service.init();

        assertThat(service.getWordCount()).isEqualTo(1);
        assertThat(service.filter("这是内测词")).isEqualTo("这是***");
        // 数据库词表非空时应以库为准，内置兜底词不生效
        assertThat(service.contains("赌博")).isFalse();
    }

    @Test
    void initFallsBackToBuiltInWordsWhenTableIsEmpty() {
        when(repository.findAllByEnabledTrue()).thenReturn(List.of());

        service.init();

        assertThat(service.getWordCount()).isEqualTo(5);
        assertThat(service.filter("这里有人赌博")).isEqualTo("这里有人**");
    }

    @Test
    void containsDetectsBuiltInWords() {
        when(repository.findAllByEnabledTrue()).thenReturn(List.of());
        service.init();

        assertThat(service.contains("快来赌博")).isTrue();
        assertThat(service.contains("裸聊吗")).isTrue();
    }

    @Test
    void containsReturnsFalseForCleanText() {
        when(repository.findAllByEnabledTrue()).thenReturn(List.of());
        service.init();

        assertThat(service.contains("今天天气不错")).isFalse();
        assertThat(service.contains("")).isFalse();
    }

    @Test
    void filterMasksSingleWord() {
        when(repository.findAllByEnabledTrue()).thenReturn(List.of());
        service.init();

        assertThat(service.filter("你赌博了吗")).isEqualTo("你**了吗");
    }

    @Test
    void filterMasksMultipleWords() {
        when(repository.findAllByEnabledTrue()).thenReturn(List.of());
        service.init();

        assertThat(service.filter("赌博诈骗")).isEqualTo("****");
    }

    @Test
    void filterKeepsCleanTextUnchanged() {
        when(repository.findAllByEnabledTrue()).thenReturn(List.of());
        service.init();

        String clean = "晚上一起吃饭吗";
        assertThat(service.filter(clean)).isEqualTo(clean);
    }

    @Test
    void reloadRebuildsTrieSoRemovedWordsAreNoLongerMasked() {
        when(repository.findAllByEnabledTrue()).thenReturn(List.of(word("旧词")));
        service.init();
        assertThat(service.contains("旧词")).isTrue();

        when(repository.findAllByEnabledTrue()).thenReturn(List.of(word("新词")));
        service.reload();

        // 重建必须换新实例，否则增量 build 会残留已删除的词
        assertThat(service.contains("旧词")).isFalse();
        assertThat(service.contains("新词")).isTrue();
        assertThat(service.getWordCount()).isEqualTo(1);
    }

    @Test
    void reloadKeepsPreviousWordsWhenDatabaseFails() {
        when(repository.findAllByEnabledTrue()).thenReturn(List.of(word("已生效词")));
        service.init();

        when(repository.findAllByEnabledTrue()).thenThrow(new RuntimeException("db down"));
        service.reload();

        assertThat(service.contains("已生效词")).isTrue();
        assertThat(service.getWordCount()).isEqualTo(1);
    }

    @Test
    void reloadKeepsPreviousWordsWhenNoWordEnabled() {
        when(repository.findAllByEnabledTrue()).thenReturn(List.of(word("已生效词")));
        service.init();

        when(repository.findAllByEnabledTrue()).thenReturn(List.of());
        service.reload();

        assertThat(service.contains("已生效词")).isTrue();
        assertThat(service.getWordCount()).isEqualTo(1);
    }

    @Test
    void reloadNormalizesWhitespaceAndDuplicates() {
        when(repository.findAllByEnabledTrue())
                .thenReturn(List.of(word(" 重复词 "), word("重复词"), word("   "), word(null)));

        service.init();

        assertThat(service.getWordCount()).isEqualTo(1);
        assertThat(service.filter("重复词")).isEqualTo("***");
    }

    @Test
    void reconcilePicksUpChangesMissedByPubSub() {
        when(repository.findAllByEnabledTrue()).thenReturn(List.of(word("旧词")));
        service.init();

        when(repository.findAllByEnabledTrue()).thenReturn(List.of(word("新词")));
        service.reconcile();

        assertThat(service.contains("新词")).isTrue();
        assertThat(service.contains("旧词")).isFalse();
    }

    private static SensitiveWord word(String value) {
        SensitiveWord entity = new SensitiveWord();
        entity.setWord(value);
        return entity;
    }
}

