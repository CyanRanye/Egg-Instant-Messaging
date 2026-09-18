package com.im.pivot.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Gender 单元测试：验证性别的显示名映射。
 */
class GenderTest {

    @Test
    void maleDisplaysAsMen() {
        assertEquals("男", Gender.MALE.getDisplayName());
    }

    @Test
    void femaleDisplaysAsWomen() {
        assertEquals("女", Gender.FEMALE.getDisplayName());
    }

    @Test
    void secretDisplaysAsHidden() {
        assertEquals("保密", Gender.SECRET.getDisplayName());
    }

    @Test
    void hasThreeEnumConstants() {
        assertEquals(3, Gender.values().length);
    }
}