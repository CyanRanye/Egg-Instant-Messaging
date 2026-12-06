package com.im.common.log;

/**
 * 日志开关的兜底默认值（全模块生效）。
 *
 * <p>生产环境的开关已迁移到 Nacos 配置 {@code im.log.file-enabled}，由
 * logback-spring.xml 的 {@code <springProperty>} 注入到 logback 上下文属性
 * {@code LOG_FILE_ENABLED}，再由 {@link LogFileEnabledCondition} 读取，改 Nacos 后重启模块生效。
 *
 * <p>本字段仅在 logback 上下文属性缺失时兜底（单元测试走普通 JoranConfigurator、
 * 不解析 springProperty），业务代码无需修改本类。
 */
public final class LogConfig {
    /** 兜底默认：true=写文件，false=不写文件；生产以 Nacos im.log.file-enabled 为准 */
    public static volatile boolean LOG_FILE_ENABLED =true;

    private LogConfig() {
    }
}
