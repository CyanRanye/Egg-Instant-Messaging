package com.im.pivot.log;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 日志文件分块读取。
 *
 * <p>单个窗口最长 8 小时，压测时可能到几百 MB，因此从不整文件读入内存：
 * 一律按块（{@value #CHUNK} 字节）从目标位置向两侧扩展，只取需要的行。
 * 三个入口对应页面三种操作：</p>
 * <ul>
 *   <li>{@link #tail} 打开文件时看最后 N 行</li>
 *   <li>{@link #before} 向上翻更多历史</li>
 *   <li>{@link #since} 追尾刷新时只取上次之后的新增内容</li>
 * </ul>
 */
public final class LogFileReader {

    /** 每次向前/向后扩展的块大小 */
    private static final int CHUNK = 64 * 1024;

    /** 单次响应最多读取的字节数，防止一次拉太多把响应撑爆 */
    private static final int MAX_BYTES = 1024 * 1024;

    /** 单行最大字符数：超长行（如内嵌的超长 JSON、堆栈参数）截断，避免前端渲染卡死 */
    private static final int MAX_LINE_CHARS = 4000;

    private LogFileReader() {
    }

    /**
     * 一次读取的结果。
     *
     * @param lines         行内容（已按 \n 切分、去掉行尾 \r、超长行已截断）
     * @param startOffset   本批第一行的起始字节位置，向上翻页时作为游标
     * @param endOffset     本批末尾的字节位置，追尾时作为下次的游标
     * @param hasMoreBefore 起点之前还有内容（可继续向上翻页）
     * @param hasMoreAfter  终点之后还有内容（追尾需继续拉）
     * @param lineTrimmed   是否发生过超长行截断
     */
    public record Chunk(List<String> lines, long startOffset, long endOffset,
                        boolean hasMoreBefore, boolean hasMoreAfter, boolean lineTrimmed) {
    }

    /**
     * 文件末尾的 maxLines 行
     */
    public static Chunk tail(Path file, int maxLines) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            long size = raf.length();
            if (size == 0) {
                return new Chunk(List.of(), 0, 0, false, false, false);
            }
            long start = size;
            Deque<byte[]> blocks = new ArrayDeque<>();
            while (start > 0) {
                int step = (int) Math.min(CHUNK, start);
                start -= step;
                blocks.addFirst(read(raf, start, step));
                if (countNewlines(blocks) > maxLines || start == 0 || size - start >= MAX_BYTES) {
                    break;
                }
            }
            byte[] data = concat(blocks);
            List<int[]> spans = spans(data, true);

            // 起点落在行中间时，第一段是不完整的旧行，丢掉它
            if (startsMidLine(raf, start) && !spans.isEmpty()) {
                spans = new ArrayList<>(spans.subList(1, spans.size()));
            }
            if (spans.isEmpty()) {
                return new Chunk(List.of(), size, size, false, false, false);
            }
            List<int[]> page = tail(spans, maxLines);
            Lines result = toLines(data, page);
            // startOffset 必须指向"本批第一行"的行首，否则向上翻页会错位
            long pageStart = start + page.get(0)[0];
            return new Chunk(result.items(), pageStart, size, pageStart > 0, false, result.trimmed());
        }
    }

    /**
     * 向上翻一页：读取 {@code beforeOffset} 之前的 maxLines 行
     */
    public static Chunk before(Path file, long beforeOffset, int maxLines) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            long size = raf.length();
            long end = Math.min(Math.max(beforeOffset, 0), size);
            if (end <= 0) {
                return new Chunk(List.of(), 0, 0, false, false, false);
            }
            long start = end;
            Deque<byte[]> blocks = new ArrayDeque<>();
            while (start > 0) {
                int step = (int) Math.min(CHUNK, start);
                start -= step;
                blocks.addFirst(read(raf, start, step));
                if (countNewlines(blocks) > maxLines || start == 0 || end - start >= MAX_BYTES) {
                    break;
                }
            }
            byte[] data = concat(blocks);
            // end 正是下一页的第一行行首，因此末尾不补残行，避免与下一页重复
            List<int[]> spans = spans(data, false);

            if (startsMidLine(raf, start) && !spans.isEmpty()) {
                spans = new ArrayList<>(spans.subList(1, spans.size()));
            }
            if (spans.isEmpty()) {
                return new Chunk(List.of(), end, end, false, false, false);
            }
            List<int[]> page = tail(spans, maxLines);
            Lines result = toLines(data, page);
            long pageStart = start + page.get(0)[0];
            return new Chunk(result.items(), pageStart, end, pageStart > 0, false, result.trimmed());
        }
    }

    /**
     * 追尾：读取 {@code offset} 之后的新增内容，最多 maxLines 行。
     *
     * <p>文件被重建（长度比游标还短，例如手工删文件后 logback 重新开窗）时游标失效，
     * 返回 {@code hasMoreBefore=true} 让前端重置视图。</p>
     */
    public static Chunk since(Path file, long offset, int maxLines) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            long size = raf.length();
            boolean reset = offset > size;
            long from = Math.min(Math.max(offset, 0), size);
            if (from >= size) {
                return new Chunk(List.of(), size, size, reset, false, false);
            }
            int len = (int) Math.min(MAX_BYTES, size - from);
            byte[] data = read(raf, from, len);
            boolean reachesEof = from + len == size;

            // 未到文件尾时最后一段可能被块边界截断，丢弃
            List<int[]> spans = spans(data, reachesEof);
            if (spans.isEmpty()) {
                return new Chunk(List.of(), from, from, reset, true, false);
            }
            List<int[]> page = spans.size() > maxLines ? spans.subList(0, maxLines) : spans;
            Lines result = toLines(data, page);

            int lineEnd = page.get(page.size() - 1)[1];
            int cursor = lineEnd;
            // 游标跳过该行行尾的 \r\n，保证下次从下一行行首开始
            if (cursor < data.length && data[cursor] == '\r') {
                cursor++;
            }
            if (cursor < data.length && data[cursor] == '\n') {
                cursor++;
            }
            long endOffset = from + cursor;
            boolean hasMoreAfter = endOffset < size;
            return new Chunk(result.items(), from, endOffset, reset, hasMoreAfter, result.trimmed());
        }
    }

    /**
     * 扫描行边界，返回 [start, end) 切片（end 已排除行尾 \r）
     *
     * @param includeLastFragment 末尾没有换行时，是否把最后一段也算作一行
     */
    private static List<int[]> spans(byte[] data, boolean includeLastFragment) {
        List<int[]> spans = new ArrayList<>();
        int lineStart = 0;
        for (int i = 0; i < data.length; i++) {
            if (data[i] == '\n') {
                int end = i;
                if (end > lineStart && data[end - 1] == '\r') {
                    end--;
                }
                spans.add(new int[]{lineStart, end});
                lineStart = i + 1;
            }
        }
        if (includeLastFragment && lineStart < data.length) {
            int end = data.length;
            if (end > lineStart && data[end - 1] == '\r') {
                end--;
            }
            spans.add(new int[]{lineStart, end});
        }
        return spans;
    }

    /** 取列表末尾 n 个元素 */
    private static List<int[]> tail(List<int[]> list, int n) {
        if (list.size() <= n) {
            return list;
        }
        return list.subList(list.size() - n, list.size());
    }

    private static Lines toLines(byte[] data, List<int[]> spans) {
        List<String> lines = new ArrayList<>(spans.size());
        boolean trimmed = false;
        for (int[] span : spans) {
            int from = span[0];
            int len = span[1] - span[0];
            if (len > MAX_LINE_CHARS) {
                len = MAX_LINE_CHARS;
                trimmed = true;
            }
            lines.add(new String(data, from, len, StandardCharsets.UTF_8));
        }
        return new Lines(lines, trimmed);
    }

    private record Lines(List<String> items, boolean trimmed) {
    }

    private static byte[] concat(Deque<byte[]> blocks) {
        int total = 0;
        for (byte[] block : blocks) {
            total += block.length;
        }
        byte[] data = new byte[total];
        int pos = 0;
        for (byte[] block : blocks) {
            System.arraycopy(block, 0, data, pos, block.length);
            pos += block.length;
        }
        return data;
    }

    /** 起点是否落在某行中间：前一字节不是换行，说明首段是被切开的残行 */
    private static boolean startsMidLine(RandomAccessFile raf, long start) throws IOException {
        if (start <= 0) {
            return false;
        }
        raf.seek(start - 1);
        int prev = raf.read();
        return prev != '\n' && prev != '\r';
    }

    private static byte[] read(RandomAccessFile raf, long pos, int len) throws IOException {
        byte[] buf = new byte[len];
        raf.seek(pos);
        raf.readFully(buf);
        return buf;
    }

    private static int countNewlines(Deque<byte[]> blocks) {
        int count = 0;
        for (byte[] block : blocks) {
            for (byte b : block) {
                if (b == '\n') {
                    count++;
                }
            }
        }
        return count;
    }

    /** 文件是否存在且可读 */
    public static boolean readable(Path file) {
        return Files.isRegularFile(file) && Files.isReadable(file);
    }
}
