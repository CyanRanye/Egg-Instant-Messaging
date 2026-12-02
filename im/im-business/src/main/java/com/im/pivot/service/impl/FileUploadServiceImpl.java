package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 聊天文件上传服务（图片 / 语音 / 视频）
 * 统一走对象存储，图片落 {chat-images/}、语音落 {chat-mp3/}、
 * 视频落 {chat-mp4/}，对外地址是 {/uploads/...}
 * 本服务只负责校验与落库，返回 {ChatUploadResult}；
 * 具体 HTTP 状态与响应体由 Controller 组装
 */
@Service
@RequiredArgsConstructor
public class FileUploadServiceImpl implements FileUploadService {
    /**
     * 聊天图片在对象存储中的 key 前缀（对外仍是 /uploads/chat-images/...）
     */
    private static final String CHAT_IMAGE_PREFIX = "chat-images/";
    /**
     * 举报证据图片在对象存储中的 key 前缀（对外 /uploads/report/...）
     */
    private static final String REPORT_IMAGE_PREFIX = "report/";
    /**
     * 聊天语音在对象存储中的 key 前缀（对外 /uploads/chat-mp3/...）
     */
    private static final String CHAT_VOICE_PREFIX = "chat-mp3/";
    /**
     * 聊天视频在对象存储中的 key 前缀（对外 /uploads/chat-mp4/...）
     */
    private static final String CHAT_VIDEO_PREFIX = "chat-mp4/";
    /**
     * 放宽的安全配置
     */
    private static final Pattern EXTENSION_PATTERN =
            Pattern.compile("^\\.(jpg|jpeg|png|gif|webp|bmp)$", Pattern.CASE_INSENSITIVE);
    /**
     * 语音收 mp3（Web 端 lamejs）与 m4a（App 端 MediaCodec AAC）。
     * m4a 是 ISO BMFF 容器，内容校验按 MP4 嗅探放行。
     */
    private static final Pattern VOICE_EXTENSION_PATTERN =
            Pattern.compile("^\\.(mp3|m4a)$", Pattern.CASE_INSENSITIVE);
    /** 视频只收 mp4（容器为 ISO BMFF），其余封装格式一律拒绝 */
    private static final Pattern VIDEO_EXTENSION_PATTERN =
            Pattern.compile("^\\.mp4$", Pattern.CASE_INSENSITIVE);
    /** 图片大小上限：8MB */
    private static final long MAX_IMAGE_SIZE = 8 * 1024 * 1024;
    /** 语音大小上限：60s @ 48kbps 单声道约 360KB，留足余量也挡住恶意大文件 */
    private static final long MAX_VOICE_SIZE = 4 * 1024 * 1024;
    /** 视频大小上限：100MB，与 Nacos 的 500MB multipart 上限共同兜住 */
    private static final long MAX_VIDEO_SIZE = 100 * 1024 * 1024;

    private final ObjectStorageService storage;

    /** 上传聊天图片。 */
    @Override
    public ChatUploadResult uploadChatImage(MultipartFile file) {
        return uploadImage(file, CHAT_IMAGE_PREFIX, "img_");
    }

    /** 上传举报证据图片，固定落 report/ 前缀。 */
    @Override
    public ChatUploadResult uploadReportImage(MultipartFile file) {
        return uploadImage(file, REPORT_IMAGE_PREFIX, "report_");
    }

    /**
     * 图片上传公共流程：类型/大小/扩展名/魔数校验后写入指定前缀。
     */
    private ChatUploadResult uploadImage(MultipartFile file, String prefix, String fileNamePrefix) {
        try {
            if (file == null || file.isEmpty()) {
                return ChatUploadResult.fail("图片文件为空");
            }

            /**
             * 1. 声明类型初筛（真实类型以第 4 步的魔数为准，这里只挡明显不对的）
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
                return ChatUploadResult.fail("图片大小不能超过8MB");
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
             * 4. 内容校验：魔数必须与扩展名声明的格式一致
             * 只校验后缀挡不住改名木马，这里以文件内容为准
             */
            FileSignatureValidator.FileType expected =
                    FileSignatureValidator.typeOfExtension(fileExtension);
            if (expected == null || !FileSignatureValidator.isImage(expected)) {
                return ChatUploadResult.fail("不支持的文件类型");
            }
            FileSignatureValidator.FileType actual = FileSignatureValidator.sniff(file);
            if (actual != expected) {
                return ChatUploadResult.fail(rejectMessage(actual, "图片", expected));
            }

            /**
             * 5. 生成唯一文件名并落库到对象存储
             */
            String uniqueFileName = fileNamePrefix + UUID.randomUUID() + fileExtension.toLowerCase();
            storage.put(prefix + uniqueFileName, file);

            return ChatUploadResult.ok(prefix + uniqueFileName);

        } catch (IOException e) {
            return ChatUploadResult.fail("文件上传失败", e.getMessage());
        } catch (Exception e) {
            return ChatUploadResult.fail("服务器错误", e.getMessage());
        }
    }

    /** 上传私聊语音消息。 */
    @Override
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
                return ChatUploadResult.fail("仅支持 mp3 / m4a 语音文件");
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
             * 4. 内容校验：挡住把可执行文件/其他格式改名成语音的上传。
             *    MP3 = Web 端 lamejs 编码；MP4（ISO BMFF）= App 端 AAC/m4a。
             *    扩展名与真实容器必须一致，杜绝 mp4 内容改名 .mp3 绕过嗅探。
             */
            FileSignatureValidator.FileType actual = FileSignatureValidator.sniff(file);
            String ext = originalFilename.substring(lastDotIndex).toLowerCase(Locale.ROOT);
            FileSignatureValidator.FileType expected =
                    ext.equals(".m4a")
                            ? FileSignatureValidator.FileType.MP4
                            : FileSignatureValidator.FileType.MP3;
            if (actual != expected) {
                return ChatUploadResult.fail(rejectMessage(actual, "语音", expected));
            }

            /**
             * 5. 落对象存储：扩展名与真实内容保持一致（m4a 按音频服务，浏览器原生可播）
             */
            String uniqueFileName = "voice_" + UUID.randomUUID() + ext;
            storage.put(CHAT_VOICE_PREFIX + uniqueFileName, file);

            return ChatUploadResult.ok(CHAT_VOICE_PREFIX + uniqueFileName);

        } catch (IOException e) {
            return ChatUploadResult.fail("语音上传失败", e.getMessage());
        } catch (Exception e) {
            return ChatUploadResult.fail("服务器错误", e.getMessage());
        }
    }

    /** 上传聊天视频消息。 */
    @Override
    public ChatUploadResult uploadChatVideo(MultipartFile file) {
        try {
            if (file == null || file.isEmpty()) {
                return ChatUploadResult.fail("视频文件为空");
            }

            /**
             * 1. 大小校验
             */
            if (file.getSize() > MAX_VIDEO_SIZE) {
                return ChatUploadResult.fail("视频大小不能超过100MB");
            }

            /**
             * 2. 扩展名：只收 .mp4
             */
            String originalFilename = StorageKeys.safeName(file.getOriginalFilename());
            int lastDotIndex = originalFilename.lastIndexOf(".");
            if (lastDotIndex <= 0) {
                return ChatUploadResult.fail("文件缺少扩展名");
            }
            if (!VIDEO_EXTENSION_PATTERN.matcher(originalFilename.substring(lastDotIndex)).matches()) {
                return ChatUploadResult.fail("仅支持 mp4 视频文件");
            }

            /**
             * 3. Content-Type 放宽到 octet-stream（部分浏览器/系统不带准确类型）
             */
            String contentType = file.getContentType();
            if (contentType != null && !contentType.isBlank()
                    && !contentType.equalsIgnoreCase("video/mp4")
                    && !contentType.equalsIgnoreCase("video/x-m4v")
                    && !contentType.equalsIgnoreCase("application/octet-stream")) {
                return ChatUploadResult.fail("仅支持 mp4 视频文件");
            }

            /**
             * 4. 内容校验：挡住把别的容器/可执行文件改名成 .mp4 的上传
             */
            FileSignatureValidator.FileType actual = FileSignatureValidator.sniff(file);
            if (actual != FileSignatureValidator.FileType.MP4) {
                return ChatUploadResult.fail(rejectMessage(actual, "视频", FileSignatureValidator.FileType.MP4));
            }

            /**
             * 5. 落对象存储
             */
            String uniqueFileName = "video_" + UUID.randomUUID() + ".mp4";
            storage.put(CHAT_VIDEO_PREFIX + uniqueFileName, file);

            return ChatUploadResult.ok(CHAT_VIDEO_PREFIX + uniqueFileName);

        } catch (IOException e) {
            return ChatUploadResult.fail("视频上传失败", e.getMessage());
        } catch (Exception e) {
            return ChatUploadResult.fail("服务器错误", e.getMessage());
        }
    }

    /**
     * 内容与扩展名不符时的错误文案。
     * 命中可执行特征单独提示，其余统一说"与扩展名不符"，避免暴露太多探测细节。
     */
    private String rejectMessage(FileSignatureValidator.FileType actual, String kind,
                                 FileSignatureValidator.FileType expected) {
        if (FileSignatureValidator.isExecutable(actual)) {
            return "文件内容疑似可执行程序，已拒绝上传";
        }
        if (actual == FileSignatureValidator.FileType.UNKNOWN) {
            return "无法识别文件内容，请上传真实的 " + FileSignatureValidator.label(expected) + " " + kind;
        }
        return "文件内容与扩展名不符（实际为 " + FileSignatureValidator.label(actual)
                + "），请上传真实的 " + FileSignatureValidator.label(expected) + " " + kind;
    }
}
