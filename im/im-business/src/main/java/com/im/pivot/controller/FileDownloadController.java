package com.im.pivot.controller;

import com.im.pivot.storage.LocalObjectStorageService;
import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageObjectNotFoundException;
import com.im.pivot.storage.StoredObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 桌面端文件下载控制器。
 */
@Controller
public class FileDownloadController {
    private static final Logger log = LoggerFactory.getLogger(FileDownloadController.class);

    private static final String FILENAME = "EIM即时通讯平台.exe";
    /** 对象 key：沿用 uploads/ 相对路径语义，存量本地文件与 OSS 对象使用同一个 key */
    private static final String OBJECT_KEY = FILENAME;

    private final ObjectStorageService storage;
    private final LocalObjectStorageService local;

    /**
     * 构造下载控制器
     */
    public FileDownloadController(ObjectStorageService storage, LocalObjectStorageService local) {
        this.storage = storage;
        this.local = local;
    }

    /**
     * 下载桌面端安装包（对象存储优先，本地回退）
     */
    @GetMapping("/api/download")
    public ResponseEntity<Resource> downloadFile() {
        StoredObject object = resolveObject();
        if (object == null) {
            throw new RuntimeException("文件不存在或无法读取");
        }

        try {
            String encodedFilename = URLEncoder.encode(FILENAME, StandardCharsets.UTF_8)
                    .replaceAll("\\+", "%20");
            String fallbackName = FILENAME.replaceAll("[^\\x00-\\x7F]", "_");

            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename=\"" + fallbackName + "\"; filename*=UTF-8''" + encodedFilename);
            if (object.size() >= 0) {
                builder.contentLength(object.size());
            }
            return builder.body(object.toResource());
        } catch (Exception e) {
            throw new RuntimeException("文件下载失败", e);
        }
    }

    /**
     * 优先对象存储，失败或对象不存在时回退本地 uploads/。
     */
    private StoredObject resolveObject() {
        try {
            return storage.get(OBJECT_KEY);
        } catch (StorageObjectNotFoundException e) {
            log.debug("[下载] 对象存储中不存在 {}，尝试本地回退", OBJECT_KEY);
        } catch (Exception e) {
            log.warn("[下载] 对象存储读取 {} 失败，尝试本地回退: {}", OBJECT_KEY, e.toString());
        }

        try {
            return local.get(OBJECT_KEY);
        } catch (StorageObjectNotFoundException e) {
            return null;
        } catch (Exception e) {
            throw new RuntimeException("文件下载失败", e);
        }
    }
}
