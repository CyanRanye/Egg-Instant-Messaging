package com.im.pivot.controller;

import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.io.InputStream;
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
    // 聊天语音在对象存储中的 key 前缀（对外 /uploads/chat-mp3/...）
    private static final String CHAT_VOICE_PREFIX = "chat-mp3/";
    // 放宽的安全配置
    private static final Pattern EXTENSION_PATTERN =
            Pattern.compile("^\\.(jpg|jpeg|png|gif|webp|bmp)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern VOICE_EXTENSION_PATTERN =
            Pattern.compile("^\\.mp3$", Pattern.CASE_INSENSITIVE);
    /** 语音大小上限：60s @ 48kbps 单声道约 360KB，留足余量也挡住恶意大文件 */
    private static final long MAX_VOICE_SIZE = 4 * 1024 * 1024;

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

    /**
     * 上传私聊语音消息。
     *
     * <p>与图片共用同一套对象存储通道，只是 key 前缀换成 chat-mp3/，
     * 对外地址仍然是 /uploads/chat-mp3/xxx.mp3，S3 / 本地存储都能直接切。</p>
     *
     * <p>前端固定用 lamejs 在浏览器里编码成 MP3 再上传，所以这里只接受 mp3：
     * 不做服务端转码（镜像里没有 ffmpeg，也不该为 60 秒语音引入外部依赖）。</p>
     */
    @PostMapping("/upload-chat-voice")
    public ResponseEntity<?> uploadChatVoice(
            @RequestHeader("X-Username") String username,
            @RequestParam("file") MultipartFile file) {

        try {
            if (file == null || file.isEmpty()) {
                return errorResponse("语音文件为空");
            }

            // 1. 大小校验：60 秒语音远小于这个上限，超了基本可以判定不是正常录音
            if (file.getSize() > MAX_VOICE_SIZE) {
                return errorResponse("语音文件过大");
            }

            // 2. 扩展名：只收 .mp3
            String originalFilename = StorageKeys.safeName(file.getOriginalFilename());
            int lastDotIndex = originalFilename.lastIndexOf(".");
            if (lastDotIndex <= 0) {
                return errorResponse("文件缺少扩展名");
            }
            if (!VOICE_EXTENSION_PATTERN.matcher(originalFilename.substring(lastDotIndex)).matches()) {
                return errorResponse("仅支持 mp3 语音文件");
            }

            // 3. Content-Type 放宽到 octet-stream（部分浏览器/polyfill 不带准确类型）
            String contentType = file.getContentType();
            if (contentType != null && !contentType.isBlank()
                    && !contentType.startsWith("audio/")
                    && !contentType.equalsIgnoreCase("application/octet-stream")
                    && !contentType.equalsIgnoreCase("video/mp3")) {
                return errorResponse("仅支持音频文件上传");
            }

            // 4. 文件头校验：挡住把可执行文件改名成 .mp3 的上传
            //    MP3 帧同步字 0xFF 0xE0 或 ID3v2 的 "ID3"
            if (!looksLikeMp3(file)) {
                return errorResponse("文件内容不是合法的 MP3");
            }

            // 5. 落对象存储（统一路径 chat-mp3/）
            String uniqueFileName = "voice_" + UUID.randomUUID() + ".mp3";
            storage.put(CHAT_VOICE_PREFIX + uniqueFileName, file);

            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("path", CHAT_VOICE_PREFIX + uniqueFileName);

            return ResponseEntity.ok(response);

        } catch (IOException e) {
            return errorResponse("语音上传失败", e.getMessage());
        } catch (Exception e) {
            return errorResponse("服务器错误", e.getMessage());
        }
    }

    /** 读取前若干字节判断是否为 MP3（只读文件头，不把整个文件读进内存） */
    private boolean looksLikeMp3(MultipartFile file) {
        byte[] head = new byte[3];
        try (InputStream in = file.getInputStream()) {
            int read = in.read(head);
            if (read < 2) {
                return false;
            }
            if (read >= 3 && head[0] == 'I' && head[1] == 'D' && head[2] == '3') {
                return true;
            }
            // MPEG audio frame sync: 11 个连续的 1
            return (head[0] & 0xFF) == 0xFF && (head[1] & 0xE0) == 0xE0;
        } catch (IOException e) {
            return false;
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
