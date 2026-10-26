package com.im.pivot.service;

import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.UUID;

/**
 * 帖子文件存储服务
 */
@Service
@RequiredArgsConstructor
public class FileStorageService {

    private static final String POST_FILE_PREFIX = "tz/";
    private static final long MAX_FILE_SIZE = 60L * 1024 * 1024;

    private final ObjectStorageService storage;

    public String storeFile(MultipartFile file) throws IOException {
        // 检查文件大小
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new IOException("文件大小超过60MB限制");
        }

        String fileName = UUID.randomUUID().toString()
                + "_" + StorageKeys.safeName(file.getOriginalFilename());
        String key = POST_FILE_PREFIX + fileName;
        storage.put(key, file);

        return key; // 返回相对路径
    }
}
