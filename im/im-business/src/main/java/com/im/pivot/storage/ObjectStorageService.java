package com.im.pivot.storage;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;

/**
 * 对象存储抽象。key 使用与 /uploads 相同的相对路径（如 avatar.png、post/xxx.jpg），
 * 便于在 local 与 S3 存储之间切换而不改数据库和前端 URL。
 */
public interface ObjectStorageService {

    void put(String key, MultipartFile file) throws IOException;

    void put(String key, InputStream stream, long size, String contentType) throws IOException;

    StoredObject get(String key) throws IOException;

    /**
     * 对象总字节数；无法得知时返回 -1。
     *
     * <p>默认实现需要完整打开一次对象，支持 HEAD/stat 的实现应覆盖，
     * 避免为了拿一个长度把整个文件读一遍。</p>
     */
    default long size(String key) throws IOException {
        try (StoredObject object = get(key)) {
            return object.size();
        }
    }

    /**
     * 读取对象的 {@code [start, endInclusive]} 闭区间字节，供 HTTP Range（视频拖动进度条）使用。
     *
     * <p>默认实现是「打开整份 + 跳过前缀 + 限长返回」，语义正确但对大文件不划算；
     * 支持原生 Range 的实现（S3、本地文件）应覆盖。</p>
     */
    default StoredObject get(String key, long start, long endInclusive) throws IOException {
        if (start < 0 || endInclusive < start) {
            throw new IllegalArgumentException("非法的字节区间: " + start + "-" + endInclusive);
        }
        StoredObject full = get(key);
        try {
            InputStream in = full.stream();
            skipFully(in, start);
            long length = endInclusive - start + 1;
            return new StoredObject(new LimitedInputStream(in, length), length, full.contentType(), key);
        } catch (IOException | RuntimeException e) {
            full.close();
            throw e;
        }
    }

    boolean exists(String key);

    void delete(String key) throws IOException;

    /**
     * 精确跳过 {@code bytes} 个字节。{@link InputStream#skip(long)} 允许返回 0，
     * 这里用单字节读兜底，避免 Range 起点偏移。
     */
    private static void skipFully(InputStream in, long bytes) throws IOException {
        long remaining = bytes;
        while (remaining > 0) {
            long skipped = in.skip(remaining);
            if (skipped > 0) {
                remaining -= skipped;
            } else if (in.read() < 0) {
                throw new IOException("对象长度不足，无法满足字节区间请求");
            } else {
                remaining--;
            }
        }
    }
}
