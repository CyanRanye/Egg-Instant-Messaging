package com.im.pivot.log;

/**
 * 固定 8 小时窗口。
 *
 * <p>与 logback 的 {@code DayWindowRollingPolicy} 保持一致：每个自然日 3 个文件，
 * 小时数 / 8 + 1 即窗口号。这里只提供窗口号的合法范围与展示区间，
 * 文件名规则由 {@link LogPaths} 统一拼装。</p>
 */
public final class LogWindow {

    /** 每日窗口数：0-8 / 8-16 / 16-24 */
    public static final int COUNT = 3;

    private LogWindow() {
    }

    /** 窗口号是否合法（1..3） */
    public static boolean isValid(int window) {
        return window >= 1 && window <= COUNT;
    }

    /** 窗口对应的时段文案，如 08:00-16:00 */
    public static String range(int window) {
        return switch (window) {
            case 1 -> "00:00-08:00";
            case 2 -> "08:00-16:00";
            case 3 -> "16:00-24:00";
            default -> "";
        };
    }
}
