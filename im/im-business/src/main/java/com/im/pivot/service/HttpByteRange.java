package com.im.pivot.service;

/**
 * 单段 HTTP Range（RFC 9110 的 {@code bytes} 单位）解析结果。
 *
 * <p>只处理单段区间：多段 Range（{@code bytes=0-1,5-6}）按规范允许忽略，
 * 这里统一退化为返回整份内容，避免实现 multipart/byteranges。</p>
 */
public record HttpByteRange(long start, long endInclusive) {

    /**
     * 区间字节数
     */
    public long length() {
        return endInclusive - start + 1;
    }

    /**
     * 用于 206 响应的 Content-Range 头
     */
    public String contentRange(long totalSize) {
        return "bytes " + start + "-" + endInclusive + "/" + totalSize;
    }

    /**
     * 解析 Range 请求头。
     *
     * @param header    形如 {@code bytes=0-1023}、{@code bytes=1024-}、{@code bytes=-500}
     * @param totalSize 对象总字节数
     * @return {@code null} 表示这个头无法识别（按规范忽略 Range，返回整份内容）
     * @throws UnsatisfiableException 语法合法但区间落在对象之外（应返回 416）
     */
    public static HttpByteRange parse(String header, long totalSize) {
        if (header == null || header.isBlank() || totalSize <= 0) {
            return null;
        }
        String value = header.trim();
        int eq = value.indexOf('=');
        if (eq <= 0 || !"bytes".equalsIgnoreCase(value.substring(0, eq).trim())) {
            return null;
        }
        String spec = value.substring(eq + 1).trim();
        // 多段或空列表：忽略，回整份
        if (spec.isEmpty() || spec.indexOf(',') >= 0) {
            return null;
        }
        int dash = spec.indexOf('-');
        if (dash < 0) {
            return null;
        }
        String startPart = spec.substring(0, dash).trim();
        String endPart = spec.substring(dash + 1).trim();

        try {
            if (startPart.isEmpty()) {
                // bytes=-N：最后 N 个字节
                if (endPart.isEmpty()) {
                    return null;
                }
                long suffix = Long.parseLong(endPart);
                if (suffix <= 0) {
                    throw new UnsatisfiableException();
                }
                return new HttpByteRange(Math.max(0, totalSize - suffix), totalSize - 1);
            }

            long start = Long.parseLong(startPart);
            if (start < 0 || start >= totalSize) {
                throw new UnsatisfiableException();
            }
            long end = endPart.isEmpty() ? totalSize - 1 : Long.parseLong(endPart);
            if (end < start) {
                // 语法不成立的区间：忽略 Range，回整份
                return null;
            }
            // 末尾允许超出对象长度，按规范截断到最后字节
            return new HttpByteRange(start, Math.min(end, totalSize - 1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 区间无法满足：起点越界，或后缀长度为 0。
     */
    public static class UnsatisfiableException extends RuntimeException {
        public UnsatisfiableException() {
            super("请求的字节区间超出对象范围");
        }
    }
}
