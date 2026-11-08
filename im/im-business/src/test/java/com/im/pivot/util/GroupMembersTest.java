package com.im.pivot.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 群成员精确匹配回归：P0-3 的核心是消除 {@code String.contains} 的子串误判，
 * 并保证踢人 / 退群只在成员确实移除时才扣人数。
 */
class GroupMembersTest {

    /** 成员含 bobby 时，bob 不是成员——子串匹配会让 bob 通过鉴权 */
    @Test
    void containsDoesNotMatchSubstring() {
        assertFalse(GroupMembers.contains("bobby,alice", "bob"));
        assertTrue(GroupMembers.contains("bob,alice", "bob"));
    }

    @Test
    void containsTrimsAndIgnoresBlankItems() {
        assertTrue(GroupMembers.contains("bob, alice ,", "alice"));
        assertFalse(GroupMembers.contains(", ,", "alice"));
        assertFalse(GroupMembers.contains(null, "alice"));
        assertFalse(GroupMembers.contains("bob,alice", null));
    }

    /** 目标不是成员时原样返回，调用方可据此判断人数是否变化 */
    @Test
    void removeKeepsOriginalWhenTargetMissing() {
        assertEquals("bobby,alice", GroupMembers.remove("bobby,alice", "bob"));
        assertEquals(2, GroupMembers.count("bobby,alice"));
    }

    @Test
    void removeDropsOnlyExactMember() {
        assertEquals("alice", GroupMembers.remove("bob,alice", "bob"));
        assertEquals("bob", GroupMembers.remove("bob,alice", "alice"));
        assertEquals(1, GroupMembers.count(GroupMembers.remove("bob,alice", "bob")));
        assertEquals(0, GroupMembers.count(GroupMembers.remove("bob", "bob")));
    }

    @Test
    void countIgnoresBlankItems() {
        assertEquals(3, GroupMembers.count("bob , alice,carl,"));
        assertEquals(0, GroupMembers.count(""));
        assertEquals(0, GroupMembers.count(null));
    }
}
