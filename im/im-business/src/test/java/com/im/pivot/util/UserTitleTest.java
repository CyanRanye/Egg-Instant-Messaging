package com.im.pivot.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * UserTitle 单元测试：验证头衔与等级映射、显示名、颜色及越界收敛逻辑。
 */
class UserTitleTest {

    @Test
    void allTitlesMapToTheirLevel() {
        for (UserTitle title : UserTitle.values()) {
            assertEquals(title, UserTitle.fromLevel(title.getLevel()),
                    () -> "fromLevel(" + title.getLevel() + ") 应返回 " + title);
            assertNotNull(title.getDisplayName());
            assertNotNull(title.getColor());
        }
    }

    @Test
    void levelFieldsAreSequentialFrom1To10() {
        assertEquals(1, UserTitle.LV1.getLevel());
        assertEquals(10, UserTitle.LV10.getLevel());
        assertEquals(10, UserTitle.values().length);
    }

    @Test
    void fromLevel_returnsCorrectTitle() {
        assertEquals(UserTitle.LV5, UserTitle.fromLevel(5));
        assertEquals(UserTitle.LV1, UserTitle.fromLevel(1));
        assertEquals(UserTitle.LV10, UserTitle.fromLevel(10));
    }

    @Test
    void fromLevel_clampsBelowRangeToLv1() {
        assertEquals(UserTitle.LV1, UserTitle.fromLevel(0));
        assertEquals(UserTitle.LV1, UserTitle.fromLevel(-3));
    }

    @Test
    void fromLevel_clampsAboveRangeToLv10() {
        assertEquals(UserTitle.LV10, UserTitle.fromLevel(99));
        assertEquals(UserTitle.LV10, UserTitle.fromLevel(10000));
    }

    @Test
    void metadataSmokeCheck() {
        assertEquals("初来乍到", UserTitle.LV1.getDisplayName());
        assertEquals("#43A047", UserTitle.LV1.getColor());
        assertEquals("永恒灯塔", UserTitle.LV10.getDisplayName());
    }
}