package com.im.common.log;

/**
 * 日志生成统一开关（全模块生效）。
 * 修改此处的值即可控制所有模块是否生成文件日志：
 *  {@code true}  = 生成文件日志（生产环境默认）
 *  {@code false} = 不生成文件日志，仅保留控制台彩色输出（开发环境建议关闭）
 * 修改后重启模块生效。
 */
public final class LogConfig {
    /** 文件日志总开关：true=写文件，false=不写文件 */
    public static volatile boolean LOG_FILE_ENABLED = false;

    private LogConfig() {
    }
}
