package com.im.common.log;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.rolling.TriggeringPolicy;
import java.io.File;
import java.time.ZoneId;

/**
 * 固定 8 小时窗口的滚动触发策略。
 * 当事件所属窗口（日期 + 窗口号）与当前活动窗口不同时触发滚动；
 * 首次事件只记录当前窗口不触发（启动时活动文件已是当前窗口文件）。
 */
public class DayWindowTriggeringPolicy implements TriggeringPolicy<ILoggingEvent> {

    /** 日期格式，需与 DayWindowRollingPolicy 保持一致 */
    private String dateFormat = "yyyy-MM-dd";

    private volatile boolean started = false;
    private volatile String activeWindowKey = null;

    @Override
    public boolean isTriggeringEvent(File activeFile, ILoggingEvent event) {
        String key = DayWindowUtils.windowKey(event.getTimeStamp(), ZoneId.systemDefault(), dateFormat);
        if (activeWindowKey == null) {
            activeWindowKey = key;
            return false;
        }
        if (!key.equals(activeWindowKey)) {
            activeWindowKey = key;
            return true;
        }
        return false;
    }

    @Override
    public void start() {
        started = true;
    }

    @Override
    public void stop() {
        started = false;
    }

    @Override
    public boolean isStarted() {
        return started;
    }

    public String getDateFormat() {
        return dateFormat;
    }

    public void setDateFormat(String dateFormat) {
        this.dateFormat = dateFormat;
    }
}
