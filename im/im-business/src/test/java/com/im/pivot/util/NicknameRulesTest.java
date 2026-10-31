package com.im.pivot.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 昵称规则单测：长度按 Unicode 码点计、不限语言、空值拒绝。
 */
class NicknameRulesTest {

    @Test
    void 空昵称被拒绝() {
        assertThrows(IllegalArgumentException.class, () -> NicknameRules.normalize(null));
        assertThrows(IllegalArgumentException.class, () -> NicknameRules.normalize(""));
        assertThrows(IllegalArgumentException.class, () -> NicknameRules.normalize("   "));
    }

    @Test
    void 中文与表情符号都允许() {
        assertEquals("张三", NicknameRules.normalize(" 张三 "));
        assertEquals("小明😀", NicknameRules.normalize("小明😀"));
        assertEquals("Ünïcode 名前", NicknameRules.normalize("Ünïcode 名前"));
    }

    @Test
    void 长度上限是36个字符() {
        String exactly36 = "a".repeat(36);
        assertEquals(exactly36, NicknameRules.normalize(exactly36));
        assertThrows(IllegalArgumentException.class, () -> NicknameRules.normalize("a".repeat(37)));

        // 36 个中文同样合法
        String chinese36 = "名".repeat(36);
        assertEquals(chinese36, NicknameRules.normalize(chinese36));
        assertThrows(IllegalArgumentException.class, () -> NicknameRules.normalize("名".repeat(37)));
    }

    @Test
    void emoji按一个字符计算() {
        // 每个 emoji 在 UTF-16 里占 2 个 char，但只算 1 个字符（码点）
        String eighteenEmoji = "😀".repeat(18);
        assertEquals(18, eighteenEmoji.codePointCount(0, eighteenEmoji.length()));
        assertEquals(36, eighteenEmoji.length());
        assertEquals(eighteenEmoji, NicknameRules.normalize(eighteenEmoji));

        // 36 个 emoji 仍在上限内；37 个才超出
        assertEquals("😀".repeat(36), NicknameRules.normalize("😀".repeat(36)));
        assertThrows(IllegalArgumentException.class, () -> NicknameRules.normalize("😀".repeat(37)));
    }

    @Test
    void 控制字符与零宽字符被清理() {
        assertEquals("张三", NicknameRules.normalize("张\u0000三\u200B"));
        assertEquals("ab", NicknameRules.normalize("a\nb"));
    }

    @Test
    void 注册时昵称为空则跟随账户号() {
        assertEquals("user_01", NicknameRules.normalizeOrDefault(null, "user_01"));
        assertEquals("user_01", NicknameRules.normalizeOrDefault("   ", "user_01"));
        assertEquals("小明", NicknameRules.normalizeOrDefault("小明", "user_01"));
        // 超长昵称截断到 36 个字符，仍然保留用户输入
        assertEquals("名".repeat(36), NicknameRules.normalizeOrDefault("名".repeat(50), "user_01"));
    }

    @Test
    void 超长账户号回退为昵称时也会截断() {
        // 账户号列是 50，昵称列是 36：回退值必须截断，否则注册时会写爆昵称列
        String longUsername = "a".repeat(50);
        assertEquals("a".repeat(36), NicknameRules.normalizeOrDefault(null, longUsername));
        assertEquals("a".repeat(36), NicknameRules.normalizeOrDefault("  ", longUsername));
    }

    @Test
    void 校验方法不抛异常() {
        assertTrue(NicknameRules.isValid("正常昵称"));
        assertFalse(NicknameRules.isValid(""));
        assertFalse(NicknameRules.isValid("a".repeat(37)));
    }
}
