package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.service.FileTransferService;
import com.im.pivot.storage.StoredObject;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 提供文件传输控制器
 * 提供文件上传、下载、共享等操作的API接口
 */
@RestController
@RequestMapping("/api/v1/files")
@RequiredArgsConstructor
public class FileTransferController {
    private final FileTransferService fileTransferService;

    /**
     * 上传文件
     */
    @PostMapping("/upload")
    public ResponseEntity<?> uploadFile(@RequestParam("file") MultipartFile file,
                                        @RequestParam("receiver") String receiver,
                                        @RequestHeader(value = "X-Username") String sender) {
        try {
            return ResponseEntity.ok(fileTransferService.uploadFile(file, receiver, sender));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    /**
     * 获取用户自己的文件列表
     */
    @GetMapping("/my-files")
    public R<?> getMyFiles(@RequestHeader(value = "X-Username") String username) {
        return R.ok(fileTransferService.getMyFiles(username));
    }

    /**
     * 获取用户共享的文件列表
     */
    @GetMapping("/shared-files")
    public R<?> getSharedFiles(@RequestParam("contact") String contact,
                               @RequestHeader(value = "X-Username") String username) {
        return R.ok(fileTransferService.getSharedFiles(username, contact));
    }

    /**
     * 删除文件
     */
    @PostMapping("/delete/{fileId}")
    public R<?> deleteFile(@PathVariable Long fileId,
                           @RequestHeader(value = "X-Username") String username) {
        fileTransferService.deleteFileForUser(fileId, username);
        return R.ok();
    }

    /**
     * 获取文件内容列表（ZIP格式）
     */
    @GetMapping("/zip-contents/{fileId}")
    public R<?> listZipContents(@PathVariable Long fileId,
                                @RequestHeader(value = "X-Username") String username) {
        return R.ok(fileTransferService.listZipContentsForUser(fileId, username));
    }

    /**
     * 下载文件
     */
    @GetMapping("/download/{fileId}")
    public ResponseEntity<?> downloadFile(@PathVariable Long fileId,
                                          @RequestHeader(value = "X-Username") String username) {
        try {
            FileTransferService.DownloadPayload payload = fileTransferService.prepareDownload(fileId, username);
            StoredObject object = payload.object();

            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, buildContentDisposition(payload.filename()));
            if (object.contentType() != null && !object.contentType().isBlank()) {
                try {
                    builder.contentType(MediaType.parseMediaType(object.contentType()));
                } catch (IllegalArgumentException ignored) {
                    /**
                     * 无法解析的 Content-Type 交给浏览器按默认类型处理
                     */
                }
            }
            if (object.size() >= 0) {
                builder.contentLength(object.size());
            }
            return builder.body(object.toResource());
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    /**
     * 构造文件下载的Content-Disposition头
     */
    private String buildContentDisposition(String filename) {
        String encodedFilename = URLEncoder.encode(filename, StandardCharsets.UTF_8)
                .replaceAll("\\+", "%20");
        String fallbackName = filename.replaceAll("[^\\x00-\\x7F]", "_");
        return "attachment; filename=\"" + fallbackName + "\"; filename*=UTF-8''" + encodedFilename;
    }
}
