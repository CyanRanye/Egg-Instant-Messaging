package com.im.common.log;

import ch.qos.logback.core.FileAppender;
import ch.qos.logback.core.rolling.RollingPolicy;
import ch.qos.logback.core.rolling.RollingPolicyBase;
import ch.qos.logback.core.rolling.RolloverFailure;
import java.time.ZonedDateTime;

/**
 * 固定 8 小时窗口的日志文件名策略。
 * 文件结构：{directory}/{yyyy-MM-dd}/{yyyy-MM-dd}-{窗口}.log
 * 启动时自动把 appender 的 file 指向"当前时刻所属窗口"的文件，
 * 滚动时旧文件保留原名（文件名已含日期与窗口号，无需重命名/压缩）。
 */
public class DayWindowRollingPolicy extends RollingPolicyBase implements RollingPolicy {

    /** 日志根目录，如 los/im-business（由 logback-spring.xml 的 LOG_HOME 注入） */
    private String directory = "uploads";

    /** 日期格式，默认 yyyy-MM-dd */
    private String dateFormat = "yyyy-MM-dd";

    private FileAppender<?> appender;

    /**
     * 设置父 appender
     */
    @Override
    public void setParent(FileAppender<?> appender) {
        super.setParent(appender);
        this.appender = appender;
    }

    /**
     * 启动策略
     */
    @Override
    public void start() {
        super.start();
        // RollingFileAppender 启动时按 <file> 属性打开文件，这里把 file 指向当前窗口文件
        if (appender != null) {
            appender.setFile(getActiveFileName());
        }
    }

    @Override
    public void rollover() throws RolloverFailure {
        // 无需重命名/压缩：旧文件本身就是按 日期-窗口 命名的
    }

    /**
     * 获取当前窗口的文件名
     * @return
     */
    @Override
    public String getActiveFileName() {
        ZonedDateTime now = ZonedDateTime.now();
        String date = DayWindowUtils.dateOf(now, dateFormat);
        int window = DayWindowUtils.windowOf(now);
        return directory + "/" + date + "/" + date + "-" + window + ".log";
    }

    public String getDirectory() {
        return directory;
    }

    public void setDirectory(String directory) {
        this.directory = directory;
    }

    public String getDateFormat() {
        return dateFormat;
    }

    public void setDateFormat(String dateFormat) {
        this.dateFormat = dateFormat;
    }
}
