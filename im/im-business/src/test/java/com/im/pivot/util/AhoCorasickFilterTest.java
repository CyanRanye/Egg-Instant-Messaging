package com.im.pivot.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Aho-Corasick 过滤器的单元测试。
 * 用 ASCII 词表做精确断言消除编码歧义，验证核心逻辑：
 * 基本命中、最长词优先、fail 链跨词复用、contains、空输入。
 */
class AhoCorasickFilterTest {

    @Test
    void 基本命中替换为等长星号() {
        AhoCorasickFilter f = new AhoCorasickFilter();
        f.build(List.of("cat", "dog"));
        assertEquals("a *** and a ***", f.filter("a cat and a dog"));
    }

    @Test
    void 中性文字保持原样() {
        AhoCorasickFilter f = new AhoCorasickFilter();
        f.build(List.of("cat", "dog"));
        String text = "the weather is fine today";
        assertEquals(text, f.filter(text));
        assertFalse(f.contains(text));
    }

    @Test
    void 重叠时优先最长词() {
        AhoCorasickFilter f = new AhoCorasickFilter();
        f.build(List.of("a", "ab", "abc"));
        // 输入 abc：同时命中 a/ab/abc，应取最长 abc，整体打码
        assertEquals("***de", f.filter("abcde"));
    }

    @Test
    void fail链向后复用命中重叠词() {
        AhoCorasickFilter f = new AhoCorasickFilter();
        f.build(List.of("ab", "bc"));
        // 输入 abcd：先命中 ab(位置0-1)；随后读到 c 时，经 fail 指针回退到前缀 "b"，
        // 继续命中 bc(位置1-2)。两词重叠，整体打码为 0-2。
        assertEquals("***d", f.filter("abcd"));
    }

    @Test
    void fail链发现共享后缀的独立词() {
        AhoCorasickFilter f = new AhoCorasickFilter();
        f.build(List.of("hers", "she", "his"));
        // 经典 AC 案例：ushers 的 she/hers 均命中
        assertTrue(f.contains("ushers"));
        // 独立命中
        assertTrue(f.contains("she reads"));
        assertFalse(f.contains("plain text here"));
    }

    @Test
    void contains检测() {
        AhoCorasickFilter f = new AhoCorasickFilter();
        f.build(List.of("foo", "bar"));
        assertTrue(f.contains("a foobar thing"));
        assertFalse(f.contains("nothing here"));
    }

    @Test
    void fail链命中只遮后缀词本身不遮前缀() {
        AhoCorasickFilter f = new AhoCorasickFilter();
        f.build(List.of("bc", "abcd"));
        // 输入 abc：只有 bc 命中（abcd 的前缀不构成完整词），应遮后缀两位，而不是整个 abc
        assertEquals("a**", f.filter("abc"));
        assertTrue(f.contains("abc"));
    }

    @Test
    void fail链继承命中仍保持最长的本来长度() {
        AhoCorasickFilter f = new AhoCorasickFilter();
        f.build(List.of("bc", "abcd"));
        // 输入 abcd：abcd 完整命中，整段打码
        assertEquals("****", f.filter("abcd"));
    }

    @Test
    void 空输入安全() {
        AhoCorasickFilter f = new AhoCorasickFilter();
        f.build(List.of("x"));
        assertEquals(null, f.filter(null));
        assertEquals("", f.filter(""));
        assertFalse(f.contains(null));
        assertFalse(f.contains(""));
    }
}