package com.im.pivot.controller;

import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import com.im.pivot.storage.StorageObjectNotFoundException;
import com.im.pivot.storage.StoredObject;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriUtils;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 对象存储模式下的 /uploads/** 回源控制器。
 * 前端仍使用 /uploads/... 地址，由 im-business 从对象存储读取并输出。
 */
@RestController
@ConditionalOnProperty(prefix = "storage", name = "type", havingValue = "s3")
public class UploadsProxyController {

    private static final String PREFIX = "/uploads/";
    private static final MediaType DEFAULT_MEDIA_TYPE = MediaType.APPLICATION_OCTET_STREAM;

    private final ObjectStorageService storage;

    public UploadsProxyController(ObjectStorageService storage) {
        this.storage = storage;
    }

    @GetMapping("/uploads/**")
    public ResponseEntity<Resource> serve(HttpServletRequest request) {
        String uri = request.getRequestURI();
        int index = uri.indexOf(PREFIX);
        if (index < 0) {
            return ResponseEntity.notFound().build();
        }

        String key;
        try {
            key = UriUtils.decode(uri.substring(index + PREFIX.length()), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
        if (!StorageKeys.isValidKey(key) || isPrivateKey(key)) {
            return ResponseEntity.notFound().build();
        }

        try {
            StoredObject object = storage.get(key);
            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .contentType(resolveMediaType(object.contentType(), key))
                    .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePublic());
            if (object.size() >= 0) {
                builder.contentLength(object.size());
            }
            return builder.body(object.toResource());
        } catch (StorageObjectNotFoundException e) {
            return ResponseEntity.notFound().build();
        } catch (IOException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /**
     * ZIP 文件有独立的鉴权下载接口，不允许通过公开的 /uploads/** 直接读取。
     *
     * <p>{@code bwl/} 是已下线的备忘录模块的历史目录，功能已移除，但历史录音仍可能留在对象存储里；
     * 继续拦截是为了避免这些曾被当作私有数据的上传物变成公开可下载。</p>
     */
    private boolean isPrivateKey(String key) {
        return key.startsWith("wj/") || key.startsWith("bwl/");
    }

    private MediaType resolveMediaType(String contentType, String key) {
        // 迁移过来的旧对象可能没有 Content-Type，按扩展名兜底，避免图片被当成附件下载
        if (contentType == null || contentType.isBlank()
                || MediaType.APPLICATION_OCTET_STREAM_VALUE.equalsIgnoreCase(contentType)) {
            contentType = StorageKeys.contentType(key);
        }
        try {
            return MediaType.parseMediaType(contentType);
        } catch (IllegalArgumentException e) {
            return DEFAULT_MEDIA_TYPE;
        }
    }
}
