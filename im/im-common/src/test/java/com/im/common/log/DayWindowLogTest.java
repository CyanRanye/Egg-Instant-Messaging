package com.im.common.log;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.LoggingEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.io.File;
import java.nio.file.Files;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 固定 8 小时窗口日志框架的测试：
 * 窗口边界、触发序列、文件名格式、真实 XML 集成（启动即写当前窗口文件）。
 */
class DayWindowLogTest {

    private static final String TEST_LOG_HOME = "uploads-test";

    @BeforeAll
    static void cleanBefore() {
        // 上次运行异常退出会残留目录，导致「关闭开关时不建目录」等断言误判
        deleteRecursively(new File(TEST_LOG_HOME));
    }

    @AfterAll
    static void cleanup() {
        LogConfig.LOG_FILE_ENABLED = true; // 恢复默认，避免影响其他测试
        deleteRecursively(new File(TEST_LOG_HOME));
    }

    // ---------- 窗口计算 ----------

    @Test
    void windowBoundaries() {
        assertEquals(1, DayWindowUtils.windowOf(now(0)));
        assertEquals(1, DayWindowUtils.windowOf(now(7)));
        assertEquals(2, DayWindowUtils.windowOf(now(8)));
        assertEquals(2, DayWindowUtils.windowOf(now(15)));
        assertEquals(3, DayWindowUtils.windowOf(now(16)));
        assertEquals(3, DayWindowUtils.windowOf(now(23)));
    }

    @Test
    void windowKeyContainsDateAndWindow() {
        assertEquals("2024-01-15-1", DayWindowUtils.windowKey(
                ZonedDateTime.of(2024, 1, 15, 7, 59, 59, 0, java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                java.time.ZoneId.systemDefault(), "yyyy-MM-dd"));
        assertEquals("2024-01-15-2", DayWindowUtils.windowKey(
                ZonedDateTime.of(2024, 1, 15, 8, 0, 0, 0, java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                java.time.ZoneId.systemDefault(), "yyyy-MM-dd"));
        assertEquals("2024-01-16-1", DayWindowUtils.windowKey(
                ZonedDateTime.of(2024, 1, 16, 0, 0, 0, 0, java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                java.time.ZoneId.systemDefault(), "yyyy-MM-dd"));
    }

    // ---------- 触发策略 ----------

    @Test
    void triggeringAcrossWindowsAndDays() {
        DayWindowTriggeringPolicy tp = new DayWindowTriggeringPolicy();
        tp.start();

        // 首次事件：只记录窗口，不触发（启动时文件已是当前窗口）
        assertFalse(tp.isTriggeringEvent(null, event(7, 59)), "首次事件不应触发");
        // 同一窗口
        assertFalse(tp.isTriggeringEvent(null, event(7, 0)), "同窗口不应触发");
        // 8 点跨窗口
        assertTrue(tp.isTriggeringEvent(null, event(8, 0)), "8 点应触发");
        // 同一窗口
        assertFalse(tp.isTriggeringEvent(null, event(8, 30)), "同窗口不应触发");
        // 16 点跨窗口
        assertTrue(tp.isTriggeringEvent(null, event(16, 0)), "16 点应触发");
        // 次日 0 点跨天
        assertTrue(tp.isTriggeringEvent(null, eventNextDay(0, 0)), "次日 0 点应触发");
    }

    // ---------- 文件名策略 ----------

    @Test
    void activeFileNameMatchesWindowStructure() {
        DayWindowRollingPolicy rp = new DayWindowRollingPolicy();
        rp.setDirectory(TEST_LOG_HOME + "/im-business");
        rp.start();

        String name = rp.getActiveFileName();
        assertTrue(name.matches(TEST_LOG_HOME + "/im-business/\\d{4}-\\d{2}-\\d{2}/\\d{4}-\\d{2}-\\d{2}-[123]\\.log"),
                "文件名应形如 uploads-test/im-business/2024-01-15/2024-01-15-2.log，实际: " + name);
    }

    // ---------- 集成：真实 XML 加载，启动即写当前窗口文件（开关 true） ----------

    @Test
    void integration_usesCurrentWindowFileOnStartup() throws Exception {
        configureWithSwitch(true);

        Logger log = context.getLogger("com.im.common.log.IntegrationTest");
        log.info("集成测试日志-1");
        log.warn("集成测试日志-2");
        log.error("集成测试日志-3");
        context.stop(); // 关闭 appender，确保文件落盘

        ZonedDateTime now = ZonedDateTime.now();
        String date = now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        int window = now.getHour() / 8 + 1;
        File f = new File(TEST_LOG_HOME + "/im-business/" + date + "/" + date + "-" + window + ".log");
        assertTrue(f.exists(), "启动后应写入当前窗口文件: " + f.getAbsolutePath());

        List<String> lines = Files.readAllLines(f.toPath());
        assertEquals(3, lines.size(), "3 条日志应全部写入当前窗口文件");
        assertTrue(lines.get(0).contains("集成测试日志-1"));
        assertTrue(lines.get(2).contains("集成测试日志-3"));
    }

    // ---------- 集成：开关 false 时不生成任何文件日志 ----------

    @Test
    void integration_noFileWhenSwitchOff() throws Exception {
        configureWithSwitch(false);

        Logger log = context.getLogger("com.im.common.log.IntegrationTest");
        log.info("开关关闭时的日志");
        log.warn("开关关闭时的日志");
        context.stop();

        File base = new File(TEST_LOG_HOME + "/im-business");
        assertFalse(base.exists(), "开关关闭时不应创建日志目录: " + base.getAbsolutePath());
    }

    private static LoggerContext context;

    private static void configureWithSwitch(boolean enabled) throws Exception {
        // Java 类统一开关：LogConfig.LOG_FILE_ENABLED
        LogConfig.LOG_FILE_ENABLED = enabled;
        context = (LoggerContext) org.slf4j.LoggerFactory.getILoggerFactory();
        context.reset();
        JoranConfigurator configurator = new JoranConfigurator();
        configurator.setContext(context);
        configurator.doConfigure(DayWindowLogTest.class.getResourceAsStream("/logback-integration.xml"));
    }

    // ---------- 工具 ----------

    private static ZonedDateTime now(int hour) {
        ZonedDateTime base = ZonedDateTime.now();
        return ZonedDateTime.of(base.getYear(), base.getMonthValue(), base.getDayOfMonth(),
                hour, 0, 0, 0, base.getZone());
    }

    private static long ts(int hour, int minute) {
        return now(hour).withMinute(minute).toInstant().toEpochMilli();
    }

    private static long tsNextDay(int hour, int minute) {
        ZonedDateTime base = ZonedDateTime.now().plusDays(1);
        return ZonedDateTime.of(base.getYear(), base.getMonthValue(), base.getDayOfMonth(),
                hour, minute, 0, 0, base.getZone()).toInstant().toEpochMilli();
    }

    private static LoggingEvent event(int hour, int minute) {
        return newEvent(ts(hour, minute));
    }

    private static LoggingEvent eventNextDay(int hour, int minute) {
        return newEvent(tsNextDay(hour, minute));
    }

    private static LoggingEvent newEvent(long ts) {
        LoggerContext ctx = new LoggerContext();
        Logger logger = ctx.getLogger("test");
        LoggingEvent e = new LoggingEvent("com.im.common.log.DayWindowLogTest", logger,
                Level.INFO, "msg", null, null);
        e.setTimeStamp(ts);
        return e;
    }

    private static void deleteRecursively(File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) {
                    deleteRecursively(c);
                }
            }
        }
        f.delete();
    }
}
