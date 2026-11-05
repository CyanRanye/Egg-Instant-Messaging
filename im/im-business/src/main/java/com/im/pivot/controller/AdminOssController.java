package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.R;
import com.im.pivot.service.OssAdminService;
import com.im.pivot.storage.OssListing;
import com.im.pivot.storage.StorageKeys;
import com.im.pivot.storage.StoredObject;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 控制台 OSS 文件管理接口。
 *
 * <p>固定操作 storage.s3.bucket（eim-uploads），请求中不接收桶参数，
 * 因此不存在跨桶访问的可能。</p>
 */
@RestController
@RequestMapping("/api/admin/oss")
@RequiredArgsConstructor
public class AdminOssController {

    private final OssAdminService ossAdminService;

    /**
     * 列举当前前缀下的子目录与文件
     */
    @EncryptedApi
    @GetMapping("/objects")
    public R<OssListing> list(@RequestParam(defaultValue = "") String prefix,
                              @RequestParam(required = false) String token) {
        return R.ok(ossAdminService.list(prefix, token));
    }

    /**
     * 上传文件（multipart 请求体已加密时无法解密，故本接口不启用报文加解密）
     */
    @PostMapping("/upload")
    public R<OssListing.OssEntry> upload(@RequestParam(defaultValue = "") String prefix,
                                         @RequestParam("file") MultipartFile file) throws IOException {
        return R.ok("上传成功", ossAdminService.upload(prefix, file));
    }

    /**
     * 新建文件夹
     */
    @EncryptedApi
    @PostMapping("/folder")
    public R<OssListing.OssEntry> createFolder(@RequestBody FolderRequest body) throws IOException {
        return R.created("文件夹已创建", ossAdminService.createFolder(body.prefix(), body.name()));
    }

    /**
     * 删除文件或整个文件夹
     */
    @EncryptedApi
    @PostMapping("/delete")
    public R<Map<String, Object>> delete(@RequestBody DeleteRequest body) throws IOException {
        int deleted = ossAdminService.delete(body.key());
        return R.ok("删除成功", Map.of("deleted", deleted));
    }

    /**
     * 下载对象：以附件形式返回，供浏览器或 Electron 保存
     */
    @GetMapping("/download")
    public ResponseEntity<Resource> download(@RequestParam String key) throws IOException {
        StoredObject object = ossAdminService.download(key);
        String filename = StorageKeys.basename(key);
        String encodedFilename = URLEncoder.encode(filename, StandardCharsets.UTF_8)
                .replaceAll("\\+", "%20");
        String fallbackName = filename.replaceAll("[^\\x00-\\x7F]", "_");

        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + fallbackName + "\"; filename*=UTF-8''" + encodedFilename);
        if (object.size() >= 0) {
            builder.contentLength(object.size());
        }
        return builder.body(object.toResource());
    }

    /** 新建文件夹请求体 */
    public record FolderRequest(String prefix, String name) {
    }

    /** 删除请求体 */
    public record DeleteRequest(String key) {
    }
}
