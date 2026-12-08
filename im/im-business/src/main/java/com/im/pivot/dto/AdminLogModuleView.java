package com.im.pivot.dto;

import java.util.List;

/**
 * 控制台日志页的模块概览。
 *
 * @param code          模块标识（等同日志目录名，如 im-business）
 * @param label         展示名
 * @param fileEnabled   该模块 Nacos 上的文件日志开关
 * @param switchSource  {@code nacos}=读到的真实配置，{@code local}=Nacos 不可用时的本地兜底
 * @param rootState     日志根目录状态：{@code ok} / {@code missing}（目录不存在）/ {@code denied}
 * @param availableDates 有日志的日期（倒序，最多 30 天）
 * @param todayWindows  今天已存在的窗口号，空表示今天还没有任何窗口日志
 */
public record AdminLogModuleView(
        String code,
        String label,
        boolean fileEnabled,
        String switchSource,
        String rootState,
        List<String> availableDates,
        List<Integer> todayWindows) {
}
