package com.im.pivot.service.impl;

import com.im.pivot.handler.GlobalExceptionHandler.ServerErrorException;
import com.im.pivot.entity.ClientPackage;
import com.im.pivot.repository.ClientPackageRepository;
import com.im.pivot.service.OssAdminService;
import com.im.pivot.storage.OssListing;
import com.im.pivot.storage.ResilientObjectStorageService;
import com.im.pivot.storage.S3ObjectStorageService;
import com.im.pivot.storage.StorageKeys;
import com.im.pivot.storage.StoredObject;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

/**
 * OSS 管理服务实现。
 *
 * <p>只在对象存储真正生效（type=s3 且连接成功）时可用；降级为本地存储时直接报错，
 * 避免控制台把本地 uploads 目录当成 OSS 管理。</p>
 */
@Service
@RequiredArgsConstructor
public class OssAdminServiceImpl implements OssAdminService {

    private static final int LIST_LIMIT = 1000;
    private static final String FOLDER_SUFFIX = "/";

    private final ResilientObjectStorageService storage;
    private final ObjectProvider<S3ObjectStorageService> s3Provider;
    private final ClientPackageRepository clientPackageRepository;

    @Override
    public OssListing list(String prefix, String continuationToken) {
        return s3().list(normalizePrefix(prefix), continuationToken, LIST_LIMIT);
    }

    @Override
    public OssListing.OssEntry upload(String prefix, MultipartFile file) throws IOException {
        if (file == null) {
            throw new IllegalArgumentException("请选择要上传的文件");
        }
        String name = StorageKeys.safeName(file.getOriginalFilename());
        String key = normalizePrefix(prefix) + name;
        requireValidKey(key);
        s3().put(key, file);
        return new OssListing.OssEntry(key, name, file.getSize(), Instant.now());
    }

    @Override
    public OssListing.OssEntry createFolder(String prefix, String name) throws IOException {
        String folder = requireValidFolderName(name);
        String key = normalizePrefix(prefix) + folder + FOLDER_SUFFIX;
        requireValidKey(key);
        s3().createFolder(key);
        return new OssListing.OssEntry(key, folder, 0, Instant.now());
    }

    @Override
    @Transactional
    public int delete(String key) throws IOException {
        requireValidKey(key);
        if (key.endsWith(FOLDER_SUFFIX)) {
            int deleted = s3().deletePrefix(key);
            // OSS 里删除了安装包目录时，同步清理数据库中的版本记录。
            List<ClientPackage> rows = clientPackageRepository.findByObjectKeyStartingWith(key);
            if (!rows.isEmpty()) {
                clientPackageRepository.deleteAll(rows);
            }
            return deleted;
        }
        s3().delete(key);
        // OSS 里删除单个安装包文件时，同步删除对应版本记录。
        clientPackageRepository.findByObjectKey(key)
                .ifPresent(clientPackageRepository::delete);
        return 1;
    }

    @Override
    public StoredObject download(String key) throws IOException {
        requireValidKey(key);
        return s3().get(key);
    }

    /**
     * 取当前生效的 S3 实现；对象存储未启用时给前端明确提示。
     */
    private S3ObjectStorageService s3() {
        if (!"s3".equals(storage.effectiveType())) {
            throw new ServerErrorException("对象存储未启用（当前为本地存储），无法管理 OSS 文件");
        }
        S3ObjectStorageService s3 = s3Provider.getIfAvailable();
        if (s3 == null || !s3.isClientReady()) {
            throw new ServerErrorException("对象存储客户端不可用，请检查 storage.s3 配置");
        }
        return s3;
    }

    private static String normalizePrefix(String prefix) {
        if (prefix == null || prefix.isBlank()) {
            return "";
        }
        String normalized = prefix.trim();
        if (!normalized.endsWith(FOLDER_SUFFIX)) {
            normalized = normalized + FOLDER_SUFFIX;
        }
        requireValidKey(normalized);
        return normalized;
    }

    /**
     * 文件夹名只能是单段名称，不允许再带路径分隔符或 . / ..
     */
    private static String requireValidFolderName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("文件夹名称不能为空");
        }
        String name = raw.trim();
        if (name.contains("/") || name.contains("\\") || ".".equals(name) || "..".equals(name)) {
            throw new IllegalArgumentException("文件夹名称不能包含路径分隔符");
        }
        if (name.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("文件夹名称包含非法字符");
        }
        return name;
    }

    private static void requireValidKey(String key) {
        if (!StorageKeys.isValidKey(key)) {
            throw new IllegalArgumentException("非法对象 key: " + key);
        }
    }
}
