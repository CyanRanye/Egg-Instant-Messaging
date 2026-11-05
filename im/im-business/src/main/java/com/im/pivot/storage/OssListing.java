package com.im.pivot.storage;

import java.time.Instant;
import java.util.List;

/**
 * 对象存储目录快照：当前前缀下的子目录与文件。
 *
 * <p>{@code nextToken} 为空表示已到末页，非空时传回同一接口继续翻页。</p>
 */
public record OssListing(
        String bucket,
        String prefix,
        List<String> folders,
        List<OssEntry> files,
        String nextToken) {

    /**
     * 单个文件；{@code name} 为去掉目录后的展示名。
     */
    public record OssEntry(String key, String name, long size, Instant lastModified) {
    }
}
