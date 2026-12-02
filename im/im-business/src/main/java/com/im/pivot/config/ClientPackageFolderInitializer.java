package com.im.pivot.config;

import com.im.pivot.storage.LocalObjectStorageService;
import com.im.pivot.storage.ResilientObjectStorageService;
import com.im.pivot.storage.S3ObjectStorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 启动时确保客户端安装包目录存在：
 * 对象存储模式创建 {@code exe/}、{@code apk/} 占位目录，本地模式创建同名目录。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClientPackageFolderInitializer implements ApplicationRunner {

    private static final List<String> FOLDERS = List.of("exe/", "apk/");

    private final ResilientObjectStorageService storage;
    private final LocalObjectStorageService local;
    private final org.springframework.beans.factory.ObjectProvider<S3ObjectStorageService> s3Provider;

    @Override
    public void run(ApplicationArguments args) {
        if ("s3".equals(storage.effectiveType())) {
            S3ObjectStorageService s3 = s3Provider.getIfAvailable();
            if (s3 == null || !s3.isClientReady()) {
                return;
            }
            for (String folder : FOLDERS) {
                try {
                    if (!s3.exists(folder)) {
                        s3.createFolder(folder);
                    }
                } catch (Exception e) {
                    log.warn("[安装包] 创建对象存储目录 {} 失败: {}", folder, e.getMessage());
                }
            }
            return;
        }
        for (String folder : FOLDERS) {
            try {
                local.ensureDirectory(folder.substring(0, folder.length() - 1));
            } catch (Exception e) {
                log.warn("[安装包] 创建本地目录 {} 失败: {}", folder, e.getMessage());
            }
        }
    }
}
