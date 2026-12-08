package com.im.pivot.dto;

import java.util.List;

/**
 * 某模块某天某窗口的日志内容
 *
 * <p>{@code exists=false} 不是错误：请求的窗口没有对应文件时返回它，
 * 页面据此显示「没有当天日志内容」，而不是弹一个读取失败。</p>
 *
 * @param exists        文件是否存在
 * @param message       不存在或读取失败时的说明
 * @param module        模块标识
 * @param label         模块展示名
 * @param date          日期 yyyy-MM-dd
 * @param window        窗口号 1/2/3
 * @param windowRange   窗口时段，如 08:00-16:00
 * @param file          相对路径（模块/日期/文件名），不暴露服务器磁盘结构
 * @param fileSize      文件字节数
 * @param lines         日志行
 * @param startOffset   本批起始字节位置，向上翻页时回传
 * @param endOffset     本批结束字节位置，追尾时回传
 * @param hasMoreBefore 前面还有更早的行
 * @param hasMoreAfter  后面还有更多新增行
 * @param lineTrimmed   有超长行被截断
 */
public record AdminLogContent(
        boolean exists,
        String message,
        String module,
        String label,
        String date,
        int window,
        String windowRange,
        String file,
        long fileSize,
        List<String> lines,
        long startOffset,
        long endOffset,
        boolean hasMoreBefore,
        boolean hasMoreAfter,
        boolean lineTrimmed) {
}
