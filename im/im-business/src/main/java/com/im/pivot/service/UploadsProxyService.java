package com.im.pivot.service;

import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import com.im.pivot.storage.StorageObjectNotFoundException;
import com.im.pivot.storage.StoredObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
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
 *
 * <p>支持单段 HTTP Range：视频/音频播放器拖动进度条时会带 {@code Range: bytes=...}，
 * 不回 206 的话浏览器只能整段重下，长视频体验会明显劣化。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadsProxyService {

    private static final String PREFIX = "/uploads/";
    private static final MediaType DEFAULT_MEDIA_TYPE = MediaType.APPLICATION_OCTET_STREAM;
    /** 声明支持按字节分片，浏览器据此才会对媒体发 Range 请求 */
    private static final String ACCEPT_RANGES_BYTES = "bytes";
    /** 媒体资源按原语义缓存 7 天；Range 分段同样可以缓存 */
    private static final CacheControl CACHE_CONTROL =
            CacheControl.maxAge(Duration.ofDays(7)).cachePublic();

    private final ObjectStorageService storage;

    /**
     * 按请求路径回源对象存储（无 Range 时返回完整内容）。
     *
     * @param uri 原始请求 URI（形如 /uploads/xxx/yyy.png）
     */
    public ResponseEntity<Resource> serve(String uri) {
        return serve(uri, null);
    }

    /**
     * 按请求路径回源对象存储。
     *
     * @param uri         原始请求 URI（形如 /uploads/xxx/yyy.png）
     * @param rangeHeader Range 请求头，可为空
     * @return 200 完整内容 / 206 片段 / 416 区间不满足 / 404 对象不存在
     */
    public ResponseEntity<Resource> serve(String uri, String rangeHeader) {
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
            if (rangeHeader == null || rangeHeader.isBlank()) {
                return fullResponse(storage.get(key), key);
            }

            long totalSize = storage.size(key);
            // 长度未知时退回整份，避免拼出错误的 Content-Range
            if (totalSize <= 0) {
                return fullResponse(storage.get(key), key);
            }

            HttpByteRange range;
            try {
                range = HttpByteRange.parse(rangeHeader, totalSize);
            } catch (HttpByteRange.UnsatisfiableException e) {
                /**
                 * 416 必须带 Content-Range: bytes * /total，浏览器才知道对象到底多大，
                 * 否则 <video> 会直接报错，而不是自己修正区间重试
                 */
                return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                        .header(HttpHeaders.CONTENT_RANGE, "bytes */" + totalSize)
                        .build();
            }
            // Range 头无法识别（多段、单位不对、区间语法错误）：按规范忽略，回整份
            if (range == null) {
                return fullResponse(storage.get(key), key);
            }

            StoredObject part = storage.get(key, range.start(), range.endInclusive());
            return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                    .contentType(resolveMediaType(part.contentType(), key))
                    // 以区间长度为准：S3 的 contentLength 在部分实现里仍是对象全长
                    .contentLength(range.length())
                    .header(HttpHeaders.ACCEPT_RANGES, ACCEPT_RANGES_BYTES)
                    .header(HttpHeaders.CONTENT_RANGE, range.contentRange(totalSize))
                    .cacheControl(CACHE_CONTROL)
                    .body(part.toResource());
        } catch (StorageObjectNotFoundException e) {
            return ResponseEntity.notFound().build();
        } catch (IOException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /**
     * 整份内容响应（200），同时声明支持 Range，播放器才会在拖动时发起分段请求
     */
    private ResponseEntity<Resource> fullResponse(StoredObject object, String key) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .contentType(resolveMediaType(object.contentType(), key))
                .header(HttpHeaders.ACCEPT_RANGES, ACCEPT_RANGES_BYTES)
                .cacheControl(CACHE_CONTROL);
        if (object.size() >= 0) {
            builder.contentLength(object.size());
        }
        return builder.body(object.toResource());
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
