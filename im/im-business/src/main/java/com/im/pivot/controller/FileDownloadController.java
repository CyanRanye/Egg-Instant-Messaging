package com.im.pivot.controller;

import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 桌面端文件下载控制器
 */
@Controller
public class FileDownloadController {
    private static final String UPLOAD_DIR = "uploads/";
    private static final String FILENAME = "EIM即时通讯平台 Setup 5.26.0-9.18.exe";

    @GetMapping("/api/download")
    public ResponseEntity<Resource> downloadFile() {
        try {
            // 构建文件路径
            Path filePath = Paths.get(UPLOAD_DIR).resolve(FILENAME).normalize();
            Resource resource = new UrlResource(filePath.toUri());

            if (resource.exists() && resource.isReadable()) {
                String encodedFilename = URLEncoder.encode(FILENAME, StandardCharsets.UTF_8)
                        .replaceAll("\\+", "%20");
                String fallbackName = FILENAME.replaceAll("[^\\x00-\\x7F]", "_");

                return ResponseEntity.ok()
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .header(HttpHeaders.CONTENT_DISPOSITION,
                                "attachment; filename=\"" + fallbackName + "\"; filename*=UTF-8''" + encodedFilename)
                        .body(resource);
            } else {
                throw new RuntimeException("文件不存在或无法读取");
            }
        } catch (Exception e) {
            throw new RuntimeException("文件下载失败", e);
        }
    }
}