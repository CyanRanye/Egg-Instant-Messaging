package com.im.pivot.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

/**
 * 本地磁盘实现：保持原有 uploads/ 目录与 URL 语义，作为默认实现和回退方案。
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
        String contentType = Files.probeContentType(target);
        return new StoredObject(
                Files.newInputStream(target),
                Files.size(target),
                contentType != null ? contentType : StorageKeys.contentType(key),
                key);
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
