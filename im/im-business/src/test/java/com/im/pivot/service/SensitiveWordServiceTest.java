package com.im.pivot.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SensitiveWordService 单元测试：验证内置词表的敏感词打码与检测能力。
 */
class SensitiveWordServiceTest {

    private SensitiveWordService service;

    @BeforeEach
    void setUp() {
        service = new SensitiveWordService();
        service.init();
    }

    @Test
    void contains_detectsBuiltInWords() {
        assertTrue(service.contains("快来赌博"));
        assertTrue(service.contains("裸聊吗"));
    }

    @Test
    void contains_returnsFalseForCleanText() {
        assertFalse(service.contains("今天天气不错"));
        assertFalse(service.contains(""));
    }

    @Test
    void filter_masksSingleWord() {
        assertEquals("你**了吗", service.filter("你赌博了吗"));
    }

    @Test
    void filter_masksMultipleWords() {
        assertEquals("****", service.filter("赌博诈骗"));
    }

    @Test
    void filter_keepsCleanTextUnchanged() {
        String clean = "晚上一起吃饭吗";
        assertEquals(clean, service.filter(clean));
    }
}