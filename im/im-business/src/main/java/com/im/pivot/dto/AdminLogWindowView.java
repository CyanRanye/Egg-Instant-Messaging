package com.im.pivot.dto;

/**
 * 某模块某天的单个窗口状态。
 *
 * @param window 窗口号 1/2/3
 * @param range  时段文案，如 16:00-24:00
 * @param exists 该窗口日志文件是否存在
 * @param size   文件字节数，不存在为 0
 */
public record AdminLogWindowView(int window, String range, boolean exists, long size) {
}
