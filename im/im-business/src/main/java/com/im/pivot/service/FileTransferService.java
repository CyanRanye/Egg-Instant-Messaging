package com.im.pivot.service;

import com.im.pivot.entity.FileTransfer;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.repository.FileTransferRepository;
import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import com.im.pivot.storage.StoredObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 文件传输服务
 */
@Service
public class FileTransferService {

    private static final String ZIP_KEY_PREFIX = "wj/";

    private final FileTransferRepository fileTransferRepository;
    private final ObjectStorageService storage;
    private final long maxFileSize;

    /**
     * 构造文件传输服务并解析上传大小上限
     */
    public FileTransferService(FileTransferRepository fileTransferRepository,
                               ObjectStorageService storage,
                               @Value("${spring.servlet.multipart.max-file-size}") String maxFileSize) {
        this.fileTransferRepository = fileTransferRepository;
        this.storage = storage;
        /**
         * 解析配置的文件大小限制（如 "500MB"）
         */
        this.maxFileSize = parseFileSize(maxFileSize);
    }

    /**
     * 保存 ZIP 文件传输记录
     */
    public FileTransfer saveFileTransfer(MultipartFile file, String senderUsername, String receiverUsername) {
        /**
         * 支持的 ZIP 文件 MIME 类型：octet-stream 是浏览器对压缩包常见的兜底类型，
         * 保留它是因为下面还有魔数校验兜底，不再等于"放行一切"
         */
        final List<String> allowedMimeTypes = Arrays.asList(
                "application/zip",
                "application/x-zip-compressed",
                "application/x-zip",
                "application/octet-stream"
        );

        /**
         * 文件名净化：去掉路径部分与控制字符，并按数据库列宽截断，
         * 避免落库失败或下载时污染 Content-Disposition
         */
        String originalFileName = StorageKeys.safeName(file.getOriginalFilename());
        if (originalFileName.length() > 255) {
            originalFileName = originalFileName.substring(0, 255);
        }

        /**
         * 验证扩展名
         */
        if (!originalFileName.toLowerCase(Locale.ROOT).endsWith(".zip")) {
            throw new RuntimeException("只允许上传ZIP文件");
        }

        /**
         * 验证 Content-Type（声明值只在"明显不是压缩包"时拒绝，真实类型以魔数为准）
         */
        String contentType = file.getContentType();
        String mime = contentType == null ? "" : contentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
        if (!mime.isEmpty() && !allowedMimeTypes.contains(mime)) {
            throw new RuntimeException("只允许上传ZIP文件");
        }

        /**
         * 验证文件内容：PK 魔数。挡住把 exe/脚本改名成 .zip 的上传
         */
        try {
            FileSignatureValidator.FileType actual = FileSignatureValidator.sniff(file);
            if (actual != FileSignatureValidator.FileType.ZIP) {
                throw new RuntimeException(FileSignatureValidator.isExecutable(actual)
                        ? "文件内容疑似可执行程序，已拒绝上传"
                        : "文件内容不是有效的 ZIP 压缩包");
            }
        } catch (IOException e) {
            throw new RuntimeException("读取文件内容失败", e);
        }

        /**
         * 验证文件大小
         */
        if (file.getSize() > maxFileSize) {
            throw new RuntimeException("文件大小不能超过" + formatFileSize(maxFileSize));
        }

        try {
            /**
             * 生成唯一文件名，数据库只存对象 key，不再存绝对路径
             */
            String key = ZIP_KEY_PREFIX + UUID.randomUUID() + ".zip";
            storage.put(key, file);

            /**
             * 保存到数据库
             */
            FileTransfer fileTransfer = new FileTransfer();
            fileTransfer.setSenderUsername(senderUsername);
            fileTransfer.setReceiverUsername(receiverUsername);
            fileTransfer.setSentTime(LocalDateTime.now());
            fileTransfer.setFilePath(key);
            fileTransfer.setFileSize(file.getSize());
            fileTransfer.setFileName(originalFileName);

            return fileTransferRepository.save(fileTransfer);
        } catch (IOException ex) {
            throw new RuntimeException("保存文件失败", ex);
        }
    }

    /**
     * 查询用户收发的全部文件
     */
    public List<FileTransfer> getFilesForUser(String username) {
        return fileTransferRepository.findBySenderUsernameOrReceiverUsername(username, username);
    }

    /**
     * 查询两个用户之间的单向文件记录
     */
    public List<FileTransfer> getFilesBetweenUsers(String user1, String user2) {
        return fileTransferRepository.findBySenderUsernameAndReceiverUsername(user1, user2);
    }

    /**
     * 上传文件（ZIP），返回落库后的记录
     */
    public FileTransfer uploadFile(MultipartFile file, String receiver, String sender) {
        return saveFileTransfer(file, sender, receiver);
    }

    /**
     * 获取用户自己的文件列表
     */
    public List<FileTransfer> getMyFiles(String username) {
        try {
            return getFilesForUser(username);
        } catch (Exception e) {
            throw new BusinessException(e.getMessage());
        }
    }

    /**
     * 获取与某位联系人互相传输的文件（双向合并）
     */
    public List<FileTransfer> getSharedFiles(String username, String contact) {
        try {
            List<FileTransfer> files = new ArrayList<>(getFilesBetweenUsers(username, contact));
            files.addAll(getFilesBetweenUsers(contact, username));
            return files;
        } catch (Exception e) {
            throw new BusinessException(e.getMessage());
        }
    }

    /**
     * 删除文件
     */
    public void deleteFileForUser(Long fileId, String username) {
        try {
            deleteFile(fileId, username);
        } catch (Exception e) {
            throw new BusinessException(e.getMessage());
        }
    }

    /**
     * 下载所需的对象与文件名（鉴权通过后返回，由 Controller 输出响应）
     */
    public record DownloadPayload(StoredObject object, String filename) {
    }

    /**
     * 准备下载：校验归属并读取对象存储
     */
    public DownloadPayload prepareDownload(Long fileId, String username) {
        try {
            FileTransfer fileTransfer = getFilesForUser(username).stream()
                    .filter(f -> f.getId().equals(fileId))
                    .findFirst()
                    .orElseThrow(() -> new RuntimeException("文件不存在或无权访问"));

            StoredObject object = storage.get(StorageKeys.toKey(fileTransfer.getFilePath()));
            String filename = fileTransfer.getFileName() != null
                    ? fileTransfer.getFileName()
                    : StorageKeys.basename(object.key());
            return new DownloadPayload(object, filename);
        } catch (IOException e) {
            throw new BusinessException(e.getMessage());
        }
    }

    /**
     * 删除文件记录与对象存储对象（仅发送者）
     */
    public void deleteFile(Long fileId, String username) {
        FileTransfer fileTransfer = fileTransferRepository.findById(fileId)
                .orElseThrow(() -> new RuntimeException("文件不存在"));

        /**
         * 验证用户是否有权限删除
         */
        if (!fileTransfer.getSenderUsername().equals(username)) {
            throw new RuntimeException("无权删除此文件");
        }

        try {
            /**
             * 删除对象存储中的文件（记录里可能是绝对路径，统一转为对象 key）
             */
            storage.delete(StorageKeys.toKey(fileTransfer.getFilePath()));
            /**
             * 删除数据库记录
             */
            fileTransferRepository.delete(fileTransfer);
        } catch (IOException ex) {
            throw new RuntimeException("删除文件失败", ex);
        }
    }

    /**
     * 把字节数格式化为可读大小
     */
    private String formatFileSize(long size) {
        if (size < 1024) return size + " B";
        int exp = (int) (Math.log(size) / Math.log(1024));
        char pre = "KMGTPE".charAt(exp - 1);
        return String.format("%.1f %sB", size / Math.pow(1024, exp), pre);
    }

    /**
     * 解析文件大小配置值（如 "500MB", "1GB"）
     */
    private long parseFileSize(String size) {
        if (size == null || size.isEmpty()) {
            return 500 * 1024 * 1024; /** 默认500MB */
        }
        size = size.trim().toUpperCase();
        long multiplier = 1;
        if (size.endsWith("KB")) {
            multiplier = 1024;
            size = size.substring(0, size.length() - 2);
        } else if (size.endsWith("MB")) {
            multiplier = 1024 * 1024;
            size = size.substring(0, size.length() - 2);
        } else if (size.endsWith("GB")) {
            multiplier = 1024 * 1024 * 1024;
            size = size.substring(0, size.length() - 2);
        } else if (size.endsWith("B")) {
            size = size.substring(0, size.length() - 1);
        }
        try {
            return Long.parseLong(size.trim()) * multiplier;
        } catch (NumberFormatException e) {
            return 500 * 1024 * 1024; /** 默认500MB */
        }
    }
}
