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
     * 下载文件
     */
    @GetMapping("/download/{fileId}")
    public ResponseEntity<?> downloadFile(@PathVariable Long fileId,
                                          @RequestHeader(value = "X-Username") String username) {
        try {
            FileTransferService.DownloadPayload payload = fileTransferService.prepareDownload(fileId, username);
            StoredObject object = payload.object();

            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, buildContentDisposition(payload.filename()))
                    .header("X-Content-Type-Options", "nosniff")
                    /**
                     * 对象存储里的 Content-Type 来自上传时的客户端声明，不能原样回给浏览器：
                     * 统一按二进制附件输出，避免被当成 HTML/脚本渲染
                     */
                    .contentType(MediaType.APPLICATION_OCTET_STREAM);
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
        // 只保留 ASCII 安全字符，避免引号/控制字符破坏响应头结构
        String fallbackName = filename.replaceAll("[^A-Za-z0-9._-]", "_");
        if (fallbackName.isBlank()) {
            fallbackName = "download";
        }
        return "attachment; filename=\"" + fallbackName + "\"; filename*=UTF-8''" + encodedFilename;
    }
}
