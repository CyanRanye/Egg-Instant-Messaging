package com.im.common.log;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 固定 8 小时窗口工具类：
 * 0-8 点  → 窗口 1
 * 8-16 点 → 窗口 2
 * 16-24 点 → 窗口 3
 */
final class DayWindowUtils {

    private DayWindowUtils() {
    }

    /** 计算某时刻所属窗口的键 */
    static String windowKey(long epochMillis, ZoneId zone, String dateFormat) {
        ZonedDateTime t = Instant.ofEpochMilli(epochMillis).atZone(zone);
        return dateOf(t, dateFormat) + "-" + windowOf(t);
    }

    static String dateOf(ZonedDateTime t, String dateFormat) {
        return t.format(DateTimeFormatter.ofPattern(dateFormat));
    }

    static int windowOf(ZonedDateTime t) {
        return t.getHour() / 8 + 1;
    }
}
