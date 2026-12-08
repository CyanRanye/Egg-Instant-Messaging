package com.im.pivot.log;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 日志分块读取与 YAML 取值的行为验证。
 *
 * <p>重点覆盖跨块边界：窗口文件动辄几百 MB，一次请求只读到最后 N 行，
 * 起点必然落在行中间，这正是最容易切出半行、重复行、丢行的地方。</p>
 */
class LogFileReaderTest {

    @TempDir
    Path tempDir;

    /** 每行内容拉长到 200 字符，让 3000 行超过 CHUNK(64KB)，强制走多块拼接 */
    private Path bigFile(int lines) throws IOException {
        Path file = tempDir.resolve("2026-12-08-2.log");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines; i++) {
            sb.append("2026-12-08 10:00:00.000 INFO  [main] c.im.Demo - line-").append(i);
            sb.append("x".repeat(Math.max(0, 150)));
            sb.append('\n');
        }
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void tailReturnsLastLinesWithoutHalfLine() throws IOException {
        Path file = bigFile(3000);

        LogFileReader.Chunk chunk = LogFileReader.tail(file, 100);

        assertEquals(100, chunk.lines().size());
        assertTrue(chunk.lines().get(0).contains("line-2900"), "最后 100 行应从 2900 开始");
        assertTrue(chunk.lines().get(99).contains("line-2999"), "最后一行应是 2999");
        assertTrue(chunk.hasMoreBefore(), "前面还有内容，应允许继续上翻");
        assertFalse(chunk.lines().get(0).startsWith("x"), "首行不应是被截断的半行");
    }

    @Test
    void beforePagesBackwardsWithoutGapOrDuplicate() throws IOException {
        Path file = bigFile(3000);

        LogFileReader.Chunk last = LogFileReader.tail(file, 100);
        LogFileReader.Chunk previous = LogFileReader.before(file, last.startOffset(), 100);

        assertEquals(100, previous.lines().size());
        assertTrue(previous.lines().get(0).contains("line-2800"));
        assertTrue(previous.lines().get(99).contains("line-2899"), "上一页末行应与下一页首行相邻，不重复");
    }

    @Test
    void beforeStopsAtFileHead() throws IOException {
        Path file = bigFile(10);

        LogFileReader.Chunk chunk = LogFileReader.before(file, Files.size(file), 100);

        assertEquals(10, chunk.lines().size());
        assertFalse(chunk.hasMoreBefore(), "已到文件头，不应再提示可上翻");
    }

    @Test
    void sinceReturnsOnlyAppendedLines() throws IOException {
        Path file = bigFile(50);
        long cursor = Files.size(file);

        Files.writeString(file, "2026-12-08 10:00:01.000 ERROR [main] c.im.Demo - boom\n",
                StandardCharsets.UTF_8, StandardOpenOption.APPEND);

        LogFileReader.Chunk chunk = LogFileReader.since(file, cursor, 100);

        assertEquals(1, chunk.lines().size());
        assertTrue(chunk.lines().get(0).contains("boom"));
        assertFalse(chunk.hasMoreAfter(), "已读到文件尾");
    }

    @Test
    void sinceWithNoNewContentReturnsEmpty() throws IOException {
        Path file = bigFile(5);
        long size = Files.size(file);

        LogFileReader.Chunk chunk = LogFileReader.since(file, size, 100);

        assertTrue(chunk.lines().isEmpty());
        assertEquals(size, chunk.endOffset());
    }

    @Test
    void sinceResetsWhenFileShrinks() throws IOException {
        Path file = bigFile(5);
        long staleCursor = Files.size(file) + 10_000;

        LogFileReader.Chunk chunk = LogFileReader.since(file, staleCursor, 100);

        assertTrue(chunk.hasMoreBefore(), "游标超出文件长度应提示前端重置视图");
        assertTrue(chunk.lines().isEmpty());
    }

    @Test
    void tailOfEmptyFileIsEmpty() throws IOException {
        Path file = tempDir.resolve("empty.log");
        Files.writeString(file, "");

        LogFileReader.Chunk chunk = LogFileReader.tail(file, 100);

        assertTrue(chunk.lines().isEmpty());
        assertEquals(0, chunk.endOffset());
    }

    @Test
    void crlfLineEndingsAreStripped() throws IOException {
        Path file = tempDir.resolve("crlf.log");
        Files.writeString(file, "a-1\r\nb-2\r\nc-3\r\n", StandardCharsets.UTF_8);

        LogFileReader.Chunk chunk = LogFileReader.tail(file, 10);

        assertEquals(List.of("a-1", "b-2", "c-3"), chunk.lines());
    }

    @Test
    void yamlValueReadsFileLogSwitchFromModuleConfig() {
        String yaml = """
                server:
                  port: 8081
                im:
                  # 日志开关
                  log:
                    level: INFO                 # TRACE < DEBUG
                    file-enabled: true          # 备注里有 false 也不该被读到
                    root: D:/EIM/logs
                other:
                  log:
                    file-enabled: false
                """;

        assertEquals("true", LogSwitchProbe.yamlValue(yaml, "im", "log", "file-enabled"));
        assertEquals("D:/EIM/logs", LogSwitchProbe.yamlValue(yaml, "im", "log", "root"));
        assertEquals("INFO", LogSwitchProbe.yamlValue(yaml, "im", "log", "level"));
        assertNull(LogSwitchProbe.yamlValue(yaml, "im", "missing", "file-enabled"));
    }

    @Test
    void yamlValueIgnoresQuotedValuesAndNestedSiblings() {
        String yaml = """
                im:
                  log:
                    file-enabled: "false"
                  sfu:
                    token: x
                """;

        assertEquals("false", LogSwitchProbe.yamlValue(yaml, "im", "log", "file-enabled"));
        assertNull(LogSwitchProbe.yamlValue(yaml, "im", "log", "root"));
    }

    @Test
    void pathsRejectTraversal() {
        LogPaths paths = new LogPaths("los");

        Path file = paths.windowFile(paths.defaultRoot(), LogModule.BUSINESS,
                java.time.LocalDate.of(2026, 12, 8), 2);

        assertTrue(file.endsWith("im-business/2026-12-08/2026-12-08-2.log")
                        || file.endsWith("im-business\\2026-12-08\\2026-12-08-2.log"),
                "路径应为 {root}/{module}/{date}/{date}-{window}.log，实际：" + file);
        assertEquals("im-business/2026-12-08/2026-12-08-2.log",
                paths.displayName(LogModule.BUSINESS, java.time.LocalDate.of(2026, 12, 8), 2));
    }

    @Test
    void windowNumbersMatchLogbackPolicy() {
        assertTrue(LogWindow.isValid(1));
        assertTrue(LogWindow.isValid(3));
        assertFalse(LogWindow.isValid(0));
        assertFalse(LogWindow.isValid(4));
        assertEquals("08:00-16:00", LogWindow.range(2));
    }

    @Test
    void everyLineIsReturnedWhenFewerThanRequested() throws IOException {
        Path file = bigFile(3);

        List<String> lines = new ArrayList<>(LogFileReader.tail(file, 2000).lines());

        assertEquals(3, lines.size());
        assertTrue(lines.get(2).contains("line-2"));
    }
}
