package com.im.pivot.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import com.im.pivot.entity.FileTransfer;
import java.util.Enumeration;
import com.im.pivot.repository.FileTransferRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * 文件传输服务
 */
@Service
public class FileTransferService {
    private final FileTransferRepository fileTransferRepository;
    private final Path fileStorageLocation;
    private final long maxFileSize;

    public FileTransferService(FileTransferRepository fileTransferRepository,
                                 @Value("${file.upload-dir}") String uploadDir,
                                 @Value("${spring.servlet.multipart.max-file-size}") String maxFileSize) {
        this.fileTransferRepository = fileTransferRepository;
        // 不在启动时创建目录，有文件保存时才创建（见 saveFileTransfer）
        this.fileStorageLocation = Paths.get(uploadDir + "wj").toAbsolutePath().normalize();
        // 解析配置的文件大小限制（如 "500MB"）
        this.maxFileSize = parseFileSize(maxFileSize);
    }

    public FileTransfer saveFileTransfer(MultipartFile file, String senderUsername, String receiverUsername) {
        // 支持的 ZIP 文件 MIME 类型
        final List<String> allowedMimeTypes = Arrays.asList(
                "application/zip",
                "application/x-zip-compressed",
                "application/x-zip",
                "application/octet-stream"
        );

        // 验证文件类型
        if (!allowedMimeTypes.contains(file.getContentType()) &&
                !file.getOriginalFilename().toLowerCase().endsWith(".zip")) {
            throw new RuntimeException("只允许上传ZIP文件");
        }

        // 验证文件大小
        if (file.getSize() > maxFileSize) {
            throw new RuntimeException("文件大小不能超过" + formatFileSize(maxFileSize));
        }

        try {
            // 有文件保存时才创建目录（避免启动时产生空目录）
            Files.createDirectories(this.fileStorageLocation);

            // 生成唯一文件名
            String fileName = UUID.randomUUID().toString() + ".zip";
            Path targetLocation = this.fileStorageLocation.resolve(fileName);
            Files.copy(file.getInputStream(), targetLocation, StandardCopyOption.REPLACE_EXISTING);

            // 保存到数据库
            FileTransfer fileTransfer = new FileTransfer();
            fileTransfer.setSenderUsername(senderUsername);
            fileTransfer.setReceiverUsername(receiverUsername);
            fileTransfer.setSentTime(LocalDateTime.now());
            fileTransfer.setFilePath(targetLocation.toString());
            fileTransfer.setFileSize(file.getSize());
            fileTransfer.setFileName(file.getOriginalFilename());

            return fileTransferRepository.save(fileTransfer);
        } catch (IOException ex) {
            throw new RuntimeException("保存文件失败", ex);
        }
    }

    public List<FileTransfer> getFilesForUser(String username) {
        return fileTransferRepository.findBySenderUsernameOrReceiverUsername(username, username);
    }

    public List<FileTransfer> getFilesBetweenUsers(String user1, String user2) {
        return fileTransferRepository.findBySenderUsernameAndReceiverUsername(user1, user2);
    }

    public void deleteFile(Long fileId, String username) {
        FileTransfer fileTransfer = fileTransferRepository.findById(fileId)
                .orElseThrow(() -> new RuntimeException("文件不存在"));

        // 验证用户是否有权限删除
        if (!fileTransfer.getSenderUsername().equals(username)) {
            throw new RuntimeException("无权删除此文件");
        }

        try {
            // 删除物理文件
            Files.deleteIfExists(Paths.get(fileTransfer.getFilePath()));
            // 删除数据库记录
            fileTransferRepository.delete(fileTransfer);
        } catch (IOException ex) {
            throw new RuntimeException("删除文件失败", ex);
        }
    }

    public List<String> listZipContents(Long fileId, String username) {
        FileTransfer fileTransfer = fileTransferRepository.findById(fileId)
                .orElseThrow(() -> new RuntimeException("文件不存在"));

        // 验证用户是否有权限查看
        if (!fileTransfer.getSenderUsername().equals(username) &&
                !fileTransfer.getReceiverUsername().equals(username)) {
            throw new RuntimeException("无权查看此文件内容");
        }

        List<String> contents = new ArrayList<>();
        Path zipPath = Paths.get(fileTransfer.getFilePath());

        try (ZipFile zipFile = new ZipFile(zipPath.toFile())) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();

            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String entryName = entry.getName();

                // 处理目录条目
                if (entry.isDirectory()) {
                    contents.add(entryName + " (目录)");
                    continue;
                }

                // 构建简化条目信息 - 只包含路径和大小
                StringBuilder entryInfo = new StringBuilder();
                entryInfo.append(entryName);  // 完整路径

                // 只添加基本文件信息
                long size = entry.getSize();
                if (size >= 0) {
                    entryInfo.append(" (").append(formatFileSize(size)).append(")");
                }

                contents.add(entryInfo.toString());
            }
        } catch (IOException ex) {
            try {
                contents = tryWithApacheCommonsCompress(zipPath);
            } catch (Exception e) {
                throw new RuntimeException("读取ZIP文件内容失败: " + ex.getMessage(), ex);
            }
        }

        // 排序逻辑保持不变
        contents.sort((a, b) -> {
            boolean aIsDir = a.contains(" (目录)");
            boolean bIsDir = b.contains(" (目录)");

            if (aIsDir && !bIsDir) return -1;
            if (!aIsDir && bIsDir) return 1;

            return a.compareTo(b);
        });

        return contents;
    }

    // 备选方案
    private List<String> tryWithApacheCommonsCompress(Path zipPath) throws IOException {
        List<String> contents = new ArrayList<>();

        try (org.apache.commons.compress.archivers.zip.ZipFile zipFile =
                     new org.apache.commons.compress.archivers.zip.ZipFile(zipPath.toFile())) {

            Enumeration<org.apache.commons.compress.archivers.zip.ZipArchiveEntry> entries = zipFile.getEntries();

            while (entries.hasMoreElements()) {
                org.apache.commons.compress.archivers.zip.ZipArchiveEntry entry = entries.nextElement();
                StringBuilder entryInfo = new StringBuilder();
                entryInfo.append(entry.getName());

                if (entry.isDirectory()) {
                    entryInfo.append(" (目录)");
                } else {
                    entryInfo.append(" (").append(formatFileSize(entry.getSize())).append(")");
                }

                contents.add(entryInfo.toString());
            }
        }

        return contents;
    }

    private String formatFileSize(long size) {
        if (size < 1024) return size + " B";
        int exp = (int) (Math.log(size) / Math.log(1024));
        char pre = "KMGTPE".charAt(exp-1);
        return String.format("%.1f %sB", size / Math.pow(1024, exp), pre);
    }

    /**
     * 解析文件大小配置值（如 "500MB", "1GB"）
     */
    private long parseFileSize(String size) {
        if (size == null || size.isEmpty()) {
            return 500 * 1024 * 1024; // 默认500MB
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
            return 500 * 1024 * 1024; // 默认500MB
        }
    }
}
