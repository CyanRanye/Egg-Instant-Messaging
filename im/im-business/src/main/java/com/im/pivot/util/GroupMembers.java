package com.im.pivot.util;

import java.util.ArrayList;
import java.util.List;

/**
 * 群成员 CSV（{@code group.members}）的精确匹配工具。
 *
 * <p>成员以逗号分隔的账户号串保存。直接用 {@link String#contains(CharSequence)} 判断
 * 是<b>子串匹配</b>：成员含 {@code bobby} 时，用户 {@code bob} 也能通过鉴权。
 * 这里的比较一律按「逗号分隔 + trim + 忽略空项」后的完整账户号做，不涉及子串。</p>
 */
public final class GroupMembers {

    private static final String SEPARATOR = ",";

    private GroupMembers() {
    }

    /** 精确判断 username 是否为成员（不是子串匹配）。 */
    public static boolean contains(String membersCsv, String username) {
        if (membersCsv == null || username == null) {
            return false;
        }
        String target = username.trim();
        if (target.isEmpty()) {
            return false;
        }
        for (String member : membersCsv.split(SEPARATOR)) {
            if (member.trim().equals(target)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 精确移除 username，返回新的成员串（逗号分隔）。
     *
     * <p>目标不存在时原样返回入参；其余项按原顺序保留（trim、去空项）。</p>
     */
    public static String remove(String membersCsv, String username) {
        if (membersCsv == null) {
            return "";
        }
        String target = username == null ? "" : username.trim();
        List<String> kept = new ArrayList<>();
        boolean removed = false;
        for (String member : membersCsv.split(SEPARATOR)) {
            String trimmed = member.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (!removed && trimmed.equals(target)) {
                removed = true;
                continue;
            }
            kept.add(trimmed);
        }
        return removed ? String.join(SEPARATOR, kept) : membersCsv;
    }

    /** 成员数（忽略空项）；用于判断踢人 / 退群后人数是否真的减少。 */
    public static int count(String membersCsv) {
        if (membersCsv == null) {
            return 0;
        }
        int count = 0;
        for (String member : membersCsv.split(SEPARATOR)) {
            if (!member.trim().isEmpty()) {
                count++;
            }
        }
        return count;
    }
}
