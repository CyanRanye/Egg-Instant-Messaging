package com.im.pivot.controller;

import com.im.pivot.service.FileTransferService;
import com.im.pivot.entity.FileTransfer;
import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import com.im.pivot.storage.StoredObject;
import com.im.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 提供文件传输控制器
 * 提供文件上传、下载、共享等操作的API接口
 */
@RestController
@RequestMapping("/api/v1/files")
@RequiredArgsConstructor
public class FileTransferController {
    private final FileTransferService fileTransferService;
    private final ObjectStorageService storage;

    /**
     * 上传文件
     */
    @PostMapping("/upload")
    public ResponseEntity<?> uploadFile(@RequestParam("file") MultipartFile file,
                                        @RequestParam("receiver") String receiver,
                                        @RequestHeader(value = "X-Username") String sender) {
        try {
            FileTransfer fileTransfer = fileTransferService.saveFileTransfer(file, sender, receiver);
            return ResponseEntity.ok(fileTransfer);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    /**
     * 获取用户自己的文件列表
     */
    @GetMapping("/my-files")
    public R<?> getMyFiles(@RequestHeader(value = "X-Username") String username) {
        try {
            List<FileTransfer> files = fileTransferService.getFilesForUser(username);
            return R.ok(files);
        } catch (Exception e) {
            return R.badRequest(e.getMessage());
        }
    }

    /**
     * 获取用户共享的文件列表
     */
    @GetMapping("/shared-files")
    public R<?> getSharedFiles(@RequestParam("contact") String contact,
                                            @RequestHeader(value = "X-Username") String username) {
        try {
            List<FileTransfer> files = fileTransferService.getFilesBetweenUsers(username, contact);
            files.addAll(fileTransferService.getFilesBetweenUsers(contact, username));
            return R.ok(files);
        } catch (Exception e) {
            return R.badRequest(e.getMessage());
        }
    }

    /**
     * 删除文件
     */
    @PostMapping("/delete/{fileId}")
    public R<?> deleteFile(@PathVariable Long fileId,
                                        @RequestHeader(value = "X-Username") String username) {
        try {
            fileTransferService.deleteFile(fileId, username);
            return R.ok();
        } catch (Exception e) {
            return R.badRequest(e.getMessage());
        }
    }

    /**
     * 获取文件内容列表（ZIP格式）
     */
    @GetMapping("/zip-contents/{fileId}")
    public R<?> listZipContents(@PathVariable Long fileId,
                                             @RequestHeader(value = "X-Username") String username) {
        try {
            List<String> contents = fileTransferService.listZipContents(fileId, username);
            return R.ok(contents);
        } catch (Exception e) {
            return R.badRequest(e.getMessage());
        }
    }

    /**
     * 下载文件
     */
    @GetMapping("/download/{fileId}")
    public ResponseEntity<?> downloadFile(@PathVariable Long fileId,
                                          @RequestHeader(value = "X-Username") String username) {
        try {
            FileTransfer fileTransfer = fileTransferService.getFilesForUser(username).stream()
                    .filter(f -> f.getId().equals(fileId))
                    .findFirst()
                    .orElseThrow(() -> new RuntimeException("文件不存在或无权访问"));

            StoredObject object = storage.get(StorageKeys.toKey(fileTransfer.getFilePath()));
            String filename = fileTransfer.getFileName() != null
                    ? fileTransfer.getFileName()
                    : StorageKeys.basename(object.key());

            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, buildContentDisposition(filename));
            if (object.contentType() != null && !object.contentType().isBlank()) {
                try {
                    builder.contentType(MediaType.parseMediaType(object.contentType()));
                } catch (IllegalArgumentException ignored) {
                    // 无法解析的 Content-Type 交给浏览器按默认类型处理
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
     * @param filename
     * @return
     */
    private String buildContentDisposition(String filename) {
        String encodedFilename = URLEncoder.encode(filename, StandardCharsets.UTF_8)
                .replaceAll("\\+", "%20");
        String fallbackName = filename.replaceAll("[^\\x00-\\x7F]", "_");
        return "attachment; filename=\"" + fallbackName + "\"; filename*=UTF-8''" + encodedFilename;
    }
}