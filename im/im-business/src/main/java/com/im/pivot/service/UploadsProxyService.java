package com.im.pivot.service;

import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import com.im.pivot.storage.StorageObjectNotFoundException;
import com.im.pivot.storage.StoredObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 对象存储模式下的 /uploads/** 回源服务。
 * 前端仍使用 /uploads/... 地址，由 im-business 从对象存储读取并输出。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadsProxyService {

    private static final String PREFIX = "/uploads/";
    private static final MediaType DEFAULT_MEDIA_TYPE = MediaType.APPLICATION_OCTET_STREAM;

    private final ObjectStorageService storage;

    /**
     * 按请求路径回源对象存储。
     *
     * @param uri 原始请求 URI（形如 /uploads/xxx/yyy.png）
     */
    public ResponseEntity<Resource> serve(String uri) {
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

    /**
     * 解析对象 Content-Type，缺失时按扩展名兜底
     */
    private MediaType resolveMediaType(String contentType, String key) {
        /**
         * 存量对象可能没有 Content-Type，按扩展名兜底，避免图片被当成附件下载
         */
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
