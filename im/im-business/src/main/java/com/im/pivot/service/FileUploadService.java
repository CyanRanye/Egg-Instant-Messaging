package com.im.pivot.service;

import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 聊天文件上传服务（图片 / 语音）。
 *
 * <p>统一走对象存储，图片落 {@code chat-images/}、语音落 {@code chat-mp3/}，
 * 对外地址仍是 {@code /uploads/chat-images/...}。</p>
 *
 * <p>本服务只负责校验与落库，返回 {@link ChatUploadResult}；
 * 具体 HTTP 状态与响应体由 Controller 组装。</p>
 */
@Service
@RequiredArgsConstructor
public class FileUploadService {
    /**
     * 聊天图片在对象存储中的 key 前缀（对外仍是 /uploads/chat-images/...）
     */
    private static final String CHAT_IMAGE_PREFIX = "chat-images/";
    /**
     * 聊天语音在对象存储中的 key 前缀（对外 /uploads/chat-mp3/...）
     */
    private static final String CHAT_VOICE_PREFIX = "chat-mp3/";
    /**
     * 放宽的安全配置
     */
    private static final Pattern EXTENSION_PATTERN =
            Pattern.compile("^\\.(jpg|jpeg|png|gif|webp|bmp)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern VOICE_EXTENSION_PATTERN =
            Pattern.compile("^\\.mp3$", Pattern.CASE_INSENSITIVE);
    /** 图片大小上限：20MB */
    private static final long MAX_IMAGE_SIZE = 20 * 1024 * 1024;
    /** 语音大小上限：60s @ 48kbps 单声道约 360KB，留足余量也挡住恶意大文件 */
    private static final long MAX_VOICE_SIZE = 4 * 1024 * 1024;

    private final ObjectStorageService storage;

    /**
     * 上传结果：成功时带 path，失败时带 error / detail
     */
    public record ChatUploadResult(boolean success, String path, String error, String detail) {
        /**
         * 成功结果：携带对象存储相对路径
         */
        public static ChatUploadResult ok(String path) {
            return new ChatUploadResult(true, path, null, null);
        }

        /**
         * 失败结果：只带错误文案
         */
        public static ChatUploadResult fail(String error) {
            return new ChatUploadResult(false, null, error, null);
        }

        /**
         * 失败结果：带错误文案与详情
         */
        public static ChatUploadResult fail(String error, String detail) {
            return new ChatUploadResult(false, null, error, detail);
        }
    }

    /**
     * 上传聊天图片
     */
    public ChatUploadResult uploadChatImage(MultipartFile file) {
        try {
            /**
             * 1. 验证文件类型（放宽MIME类型检查）
             */
            String contentType = file.getContentType();
            if (contentType == null ||
                    !(contentType.startsWith("image/") ||
                            contentType.equals("application/octet-stream"))) {
                return ChatUploadResult.fail("仅支持图片文件上传");
            }

            /**
             * 2. 验证文件大小
             */
            if (file.getSize() > MAX_IMAGE_SIZE) {
                return ChatUploadResult.fail("图片大小不能超过20MB");
            }

            /**
             * 3. 处理文件名（仅保留文件名部分，避免路径注入）
             */
            String originalFilename = StorageKeys.safeName(file.getOriginalFilename());

            /**
             * 仅验证扩展名
             */
            int lastDotIndex = originalFilename.lastIndexOf(".");
            if (lastDotIndex <= 0) {
                return ChatUploadResult.fail("文件缺少扩展名");
            }
            String fileExtension = originalFilename.substring(lastDotIndex);
            if (!EXTENSION_PATTERN.matcher(fileExtension).matches()) {
                return ChatUploadResult.fail("不支持的文件类型");
            }

            /**
             * 4. 生成唯一文件名并落库到对象存储
             */
            String uniqueFileName = "img_" + UUID.randomUUID() + fileExtension.toLowerCase();
            storage.put(CHAT_IMAGE_PREFIX + uniqueFileName, file);

            return ChatUploadResult.ok(CHAT_IMAGE_PREFIX + uniqueFileName);

        } catch (IOException e) {
            return ChatUploadResult.fail("文件上传失败", e.getMessage());
        } catch (Exception e) {
            return ChatUploadResult.fail("服务器错误", e.getMessage());
        }
    }

    /**
     * 上传私聊语音消息。
     *
     * <p>前端固定用 lamejs 在浏览器里编码成 MP3 再上传，所以这里只接受 mp3：
     * 不做服务端转码（镜像里没有 ffmpeg，也不该为 60 秒语音引入外部依赖）。</p>
     */
    public ChatUploadResult uploadChatVoice(MultipartFile file) {
        try {
            if (file == null || file.isEmpty()) {
                return ChatUploadResult.fail("语音文件为空");
            }

            /**
             * 1. 大小校验
             */
            if (file.getSize() > MAX_VOICE_SIZE) {
                return ChatUploadResult.fail("语音文件过大");
            }

            /**
             * 2. 扩展名：只收 .mp3
             */
            String originalFilename = StorageKeys.safeName(file.getOriginalFilename());
            int lastDotIndex = originalFilename.lastIndexOf(".");
            if (lastDotIndex <= 0) {
                return ChatUploadResult.fail("文件缺少扩展名");
            }
            if (!VOICE_EXTENSION_PATTERN.matcher(originalFilename.substring(lastDotIndex)).matches()) {
                return ChatUploadResult.fail("仅支持 mp3 语音文件");
            }

            /**
             * 3. Content-Type 放宽到 octet-stream（部分浏览器/polyfill 不带准确类型）
             */
            String contentType = file.getContentType();
            if (contentType != null && !contentType.isBlank()
                    && !contentType.startsWith("audio/")
                    && !contentType.equalsIgnoreCase("application/octet-stream")
                    && !contentType.equalsIgnoreCase("video/mp3")) {
                return ChatUploadResult.fail("仅支持音频文件上传");
            }

            /**
             * 4. 文件头校验：挡住把可执行文件改名成 .mp3 的上传
             */
            if (!looksLikeMp3(file)) {
                return ChatUploadResult.fail("文件内容不是合法的 MP3");
            }

            /**
             * 5. 落对象存储
             */
            String uniqueFileName = "voice_" + UUID.randomUUID() + ".mp3";
            storage.put(CHAT_VOICE_PREFIX + uniqueFileName, file);

            return ChatUploadResult.ok(CHAT_VOICE_PREFIX + uniqueFileName);

        } catch (IOException e) {
            return ChatUploadResult.fail("语音上传失败", e.getMessage());
        } catch (Exception e) {
            return ChatUploadResult.fail("服务器错误", e.getMessage());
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
            /**
             * MPEG audio frame sync: 11 个连续的 1
             */
            return (head[0] & 0xFF) == 0xFF && (head[1] & 0xE0) == 0xE0;
        } catch (IOException e) {
            return false;
        }
    }
}
