package com.im.pivot.controller;

import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 聊天文件上传控制器
 */
@RestController
@RequestMapping("/api/v1/files")
@RequiredArgsConstructor
public class FileUploadController {
    // 聊天图片在对象存储中的 key 前缀（对外仍是 /uploads/chat-images/...）
    private static final String CHAT_IMAGE_PREFIX = "chat-images/";
    // 放宽的安全配置
    private static final Pattern EXTENSION_PATTERN =
            Pattern.compile("^\\.(jpg|jpeg|png|gif|webp|bmp)$", Pattern.CASE_INSENSITIVE);

    private final ObjectStorageService storage;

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

            // 4. 处理文件名（仅保留文件名部分，避免路径注入）
            String originalFilename = StorageKeys.safeName(file.getOriginalFilename());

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

            // 5. 生成唯一文件名
            String uniqueFileName = "img_" + UUID.randomUUID() + fileExtension.toLowerCase();

            // 6. 保存文件
            storage.put(CHAT_IMAGE_PREFIX + uniqueFileName, file);

            // 7. 返回相对路径（对外不变）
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