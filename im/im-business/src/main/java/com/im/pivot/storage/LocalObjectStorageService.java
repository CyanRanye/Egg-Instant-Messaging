package com.im.pivot.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * 本地磁盘实现：保持 uploads/ 目录与 URL 语义，作为默认实现。
 */
@Service
public class LocalObjectStorageService implements ObjectStorageService {

    private final Path root;

    public LocalObjectStorageService(@Value("${file.upload-dir:uploads/}") String uploadDir) {
        this.root = Paths.get(uploadDir).toAbsolutePath().normalize();
    }

    /**
     * 本地存储根目录，启动日志中展示用。
     */
    public String rootPath() {
        return root.toString();
    }

    @Override
    public void put(String key, MultipartFile file) throws IOException {
        try (InputStream in = file.getInputStream()) {
            put(key, in, file.getSize(), file.getContentType());
        }
    }

    @Override
    public void put(String key, InputStream stream, long size, String contentType) throws IOException {
        Path target = resolve(key);
        Files.createDirectories(target.getParent());
        Files.copy(stream, target, StandardCopyOption.REPLACE_EXISTING);
    }

    @Override
    public StoredObject get(String key) throws IOException {
        Path target = resolve(key);
        if (!Files.exists(target)) {
            throw new StorageObjectNotFoundException(key);
        }
        return new StoredObject(
                Files.newInputStream(target),
                Files.size(target),
                contentTypeOf(target, key),
                key);
    }

    @Override
    public long size(String key) throws IOException {
        Path target = resolve(key);
        if (!Files.exists(target)) {
            throw new StorageObjectNotFoundException(key);
        }
        return Files.size(target);
    }

    /**
     * 本地文件的区间读取：定位到起点后只暴露 length 个字节，
     * 避免为了回一个 206 把整个视频读进内存。
     */
    @Override
    public StoredObject get(String key, long start, long endInclusive) throws IOException {
        Path target = resolve(key);
        if (!Files.exists(target)) {
            throw new StorageObjectNotFoundException(key);
        }
        long total = Files.size(target);
        if (start < 0 || endInclusive < start || start >= total) {
            throw new IllegalArgumentException("非法的字节区间: " + start + "-" + endInclusive);
        }
        long length = Math.min(endInclusive, total - 1) - start + 1;

        FileChannel channel = FileChannel.open(target, StandardOpenOption.READ);
        try {
            channel.position(start);
        } catch (IOException e) {
            channel.close();
            throw e;
        }
        InputStream in = Channels.newInputStream(channel);
        return new StoredObject(
                new LimitedInputStream(in, length),
                length,
                contentTypeOf(target, key),
                key);
    }

    /**
     * 探测本地文件类型，缺失时按扩展名兜底
     */
    private static String contentTypeOf(Path target, String key) {
        String contentType = null;
        try {
            contentType = Files.probeContentType(target);
        } catch (IOException ignored) {
            // 探测失败不阻断下载，交给扩展名兜底
        }
        return contentType != null ? contentType : StorageKeys.contentType(key);
    }

    @Override
    public boolean exists(String key) {
        try {
            return Files.exists(resolve(key));
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public void delete(String key) throws IOException {
        Files.deleteIfExists(resolve(key));
    }

    /**
     * 确保某个目录存在（安装包的 exe/、apk/ 目录在启动时创建）。
     */
    public void ensureDirectory(String key) throws IOException {
        Files.createDirectories(resolve(key));
    }

    private Path resolve(String key) {
        if (!StorageKeys.isValidKey(key)) {
            throw new IllegalArgumentException("非法对象 key: " + key);
        }
        Path target = root.resolve(key).normalize();
        if (!target.startsWith(root)) {
            throw new IllegalArgumentException("非法对象 key: " + key);
        }
        return target;
    }
}
