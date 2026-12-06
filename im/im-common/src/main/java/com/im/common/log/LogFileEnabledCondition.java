package com.im.common.log;

import ch.qos.logback.core.boolex.PropertyConditionBase;

/**
 * logback 配置文件 condition 元素使用的条件求值器。
 *
 * <p>优先读取 logback 上下文属性 {@code LOG_FILE_ENABLED}（由 logback-spring.xml 的
 * {@code <springProperty>} 从 Nacos 的 {@code im.log.file-enabled} 注入），
 * 从而只需改 Nacos 配置即可控制所有模块的文件日志生成，无需改代码重编译。
 *
 * <p>属性不存在时回退到 {@link LogConfig#LOG_FILE_ENABLED}，兼容单元测试
 * （普通 JoranConfigurator 不解析 springProperty）。
 *
 * <p>用法（logback-spring.xml）：
 * <pre>
 * &lt;springProperty scope="context" name="LOG_FILE_ENABLED" source="im.log.file-enabled" defaultValue="false"/&gt;
 * &lt;condition class="com.im.common.log.LogFileEnabledCondition"/&gt;
 * </pre>
 */
public class LogFileEnabledCondition extends PropertyConditionBase {

    /** logback 上下文属性名，由 logback-spring.xml 的 springProperty 注入 */
    public static final String PROPERTY_NAME = "LOG_FILE_ENABLED";

    @Override
    public boolean evaluate() {
        String configured = property(PROPERTY_NAME);
        if (configured != null && !configured.isBlank()) {
            return Boolean.parseBoolean(configured.trim());
        }
        // 未注入 Nacos 配置时回退到 Java 常量
        return LogConfig.LOG_FILE_ENABLED;
    }
}
