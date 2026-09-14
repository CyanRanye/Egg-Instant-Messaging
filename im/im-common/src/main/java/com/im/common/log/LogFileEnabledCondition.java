package com.im.common.log;

import ch.qos.logback.core.boolex.PropertyConditionBase;

/**
 * logback 配置文件condition元素使用的条件求值器：
 * 返回 {@link LogConfig#LOG_FILE_ENABLED} 统一开关的值，
 * 从而在 logback-spring.xml 中通过一个 Java 类控制所有模块的文件日志生成。
 * 用法（logback-spring.xml）：
 * condition class="com.im.common.log.LogFileEnabledCondition"
 */
public class LogFileEnabledCondition extends PropertyConditionBase {

    @Override
    public boolean evaluate() {
        return LogConfig.LOG_FILE_ENABLED;
    }
}
