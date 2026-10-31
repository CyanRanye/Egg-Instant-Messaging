package com.im.pivot.util;

/**
 * 用户昵称规则。
 *
 * <p>昵称只承担「展示」职责，与账号号（username）解耦：不限语言，长度上限 36 个字符，
 * 与 QQ 保持一致。长度按 Unicode 码点计算，因此一个 emoji（含代理对）算 1 个字符，
 * 不会出现「输入 18 个 emoji 就被判定超出 36 个字符」的误伤。</p>
 */
public final class NicknameRules {

    /** 昵称最大长度（按 Unicode 码点计，与 QQ 一致）。 */
    public static final int MAX_LENGTH = 36;

    private NicknameRules() {
    }

    /**
     * 规范化昵称：去除首尾空白与不可见控制字符，并校验长度。
     *
     * @param raw 用户提交的原始昵称
     * @return 可直接落库的昵称
     * @throws IllegalArgumentException 昵称为空、只含空白或超出长度上限
     */
    public static String normalize(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("昵称不能为空");
        }
        String trimmed = stripControlChars(raw).trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("昵称不能为空");
        }
        int codePoints = trimmed.codePointCount(0, trimmed.length());
        if (codePoints > MAX_LENGTH) {
            throw new IllegalArgumentException("昵称最多 " + MAX_LENGTH + " 个字符");
        }
        return trimmed;
    }

    /**
     * 宽松规范化：仅裁剪长度、清理控制字符，不因空值抛异常。
     * 用于注册时「昵称为空则自动跟随账户号」的场景。
     *
     * <p>账户号最长 50 个字符而昵称列是 36，因此回退值本身也要按 36 截断，
     * 否则超长账户号注册时会把昵称列撑爆。</p>
     */
    public static String normalizeOrDefault(String raw, String fallback) {
        String safeFallback = truncate(
                fallback == null ? "" : stripControlChars(fallback).trim(), MAX_LENGTH);
        String candidate = raw == null ? "" : stripControlChars(raw).trim();
        if (candidate.isEmpty()) {
            return safeFallback;
        }
        candidate = truncate(candidate, MAX_LENGTH);
        return candidate.isEmpty() ? safeFallback : candidate;
    }

    /** 按码点截断到最多 max 个字符 */
    private static String truncate(String value, int max) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        int codePoints = value.codePointCount(0, value.length());
        if (codePoints <= max) {
            return value;
        }
        return value.substring(0, value.offsetByCodePoints(0, max));
    }

    /**
     * 校验昵称是否合法（不抛异常版本）。
     */
    public static boolean isValid(String raw) {
        try {
            normalize(raw);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * 去掉 C0/C1 控制字符与 BOM/零宽字符，避免昵称被用来插入换行或做视觉欺骗。
     */
    private static String stripControlChars(String input) {
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); ) {
            int cp = input.codePointAt(i);
            boolean isControl = (cp >= 0x00 && cp <= 0x1F)
                    || (cp >= 0x7F && cp <= 0x9F)
                    || cp == 0x200B || cp == 0x200C || cp == 0x200D
                    || cp == 0xFEFF;
            if (!isControl) {
                sb.appendCodePoint(cp);
            }
            i += Character.charCount(cp);
        }
        return sb.toString();
    }
}
