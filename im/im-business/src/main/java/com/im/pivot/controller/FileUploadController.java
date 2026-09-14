package com.im.pivot.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 聊天文件上传控制器
 */
@RestController
@RequestMapping("/api/v1/files")
@RequiredArgsConstructor
public class FileUploadController {
    // 聊天图片存储目录
    private static final String CHAT_IMAGE_DIR = "uploads/chat-images/";
    // 放宽的安全配置
    private static final Pattern EXTENSION_PATTERN =
            Pattern.compile("^\\.(jpg|jpeg|png|gif|webp|bmp)$", Pattern.CASE_INSENSITIVE);

    @PostMapping("/upload-chat-image")
    public ResponseEntity<?> uploadChatImage(
            @RequestHeader("X-Username") String username,
            @RequestParam("file") MultipartFile file) {

        try {

            // 2. 验证文件类型（放宽MIME类型检查）
            String contentType = file.getContentType();
            if (contentType == null ||
                    !(contentType.startsWith("image/") ||
                            contentType.equals("application/octet-stream"))) {
                return errorResponse("仅支持图片文件上传");
            }

            // 3. 验证文件大小（保持20MB限制）
            long maxSize = 20 * 1024 * 1024;
            if (file.getSize() > maxSize) {
                return errorResponse("图片大小不能超过20MB");
            }

            // 4. 创建上传目录
            Path uploadPath = Paths.get(CHAT_IMAGE_DIR).toAbsolutePath().normalize();
            if (!Files.exists(uploadPath)) {
                Files.createDirectories(uploadPath);
            }

            // 5. 处理文件名（放宽文件名限制）
            String originalFilename = StringUtils.cleanPath(
                    Objects.requireNonNull(file.getOriginalFilename())
            );

            // 仅验证扩展名
            String fileExtension = "";
            int lastDotIndex = originalFilename.lastIndexOf(".");
            if (lastDotIndex > 0) {
                fileExtension = originalFilename.substring(lastDotIndex);
                if (!EXTENSION_PATTERN.matcher(fileExtension).matches()) {
                    return errorResponse("不支持的文件类型");
                }
            } else {
                return errorResponse("文件缺少扩展名");
            }

            // 6. 生成唯一文件名
            String uniqueFileName = "img_" + UUID.randomUUID() + fileExtension.toLowerCase();
            Path filePath = uploadPath.resolve(uniqueFileName).normalize();

            // 基本路径安全检查
            if (!filePath.startsWith(uploadPath)) {
                return errorResponse("非法文件路径");
            }

            // 7. 保存文件
            Files.copy(
                    file.getInputStream(),
                    filePath,
                    StandardCopyOption.REPLACE_EXISTING
            );

            // 8. 返回相对路径
            String relativePath = "chat-images/" + uniqueFileName;

            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("path", relativePath);

            return ResponseEntity.ok(response);

        } catch (IOException e) {
            return errorResponse("文件上传失败", e.getMessage());
        } catch (Exception e) {
            return errorResponse("服务器错误", e.getMessage());
        }
    }

    // 简化错误响应
    private ResponseEntity<Map<String, Object>> errorResponse(String error) {
        return errorResponse(error, null);
    }

    private ResponseEntity<Map<String, Object>> errorResponse(String error, String detail) {
        Map<String, Object> response = new HashMap<>();
        response.put("success", false);
        response.put("error", error);
        if (detail != null) {
            response.put("detail", detail);
        }
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
    }
}