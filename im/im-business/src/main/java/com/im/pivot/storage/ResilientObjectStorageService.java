package com.im.pivot.storage;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;

/**
 * 启动时检查对象存储连通性，并根据结果选择实际使用的存储：
 * <ul>
 *     <li>storage.type=s3 且连接成功 → 使用对象存储</li>
 *     <li>storage.type=s3 但连接失败/配置缺失 → 自动降级为本地存储</li>
 *     <li>storage.type=local 或未配置 → 直接使用本地存储</li>
 * </ul>
 * 该类是 {@link ObjectStorageService} 的主实现，各业务类注入到的就是它。
 */
@Service
@Primary
public class ResilientObjectStorageService implements ObjectStorageService {

    private static final Logger log = LoggerFactory.getLogger(ResilientObjectStorageService.class);

    private static final String TYPE_LOCAL = "local";
    private static final String TYPE_S3 = "s3";

    private final LocalObjectStorageService local;
    private final ObjectProvider<S3ObjectStorageService> s3Provider;
    private final StorageProperties properties;

    private volatile ObjectStorageService delegate;
    private volatile String effectiveType = TYPE_LOCAL;

    public ResilientObjectStorageService(LocalObjectStorageService local,
                                         ObjectProvider<S3ObjectStorageService> s3Provider,
                                         StorageProperties properties) {
        this.local = local;
        this.s3Provider = s3Provider;
        this.properties = properties;
        this.delegate = local;
    }

    @PostConstruct
    void init() {
        String configuredType = properties.getType() == null
                ? TYPE_LOCAL
                : properties.getType().trim();

        if (!TYPE_S3.equalsIgnoreCase(configuredType)) {
            if (!TYPE_LOCAL.equalsIgnoreCase(configuredType)) {
                log.warn("[存储] 未知 storage.type='{}'，按 local 处理", configuredType);
            }
            this.delegate = local;
            this.effectiveType = TYPE_LOCAL;
            log.info("[存储] 对象存储未启用，当前使用本地存储: type=local, dir={}", local.rootPath());
            log.info("[存储] 当前存储类型: 本地 (type=local)");
            return;
        }

        StorageProperties.S3 s3Config = properties.getS3();
        log.info("[存储] 开始检查对象存储连接: endpoint={}, bucket={}",
                s3Config.getEndpoint(), s3Config.getBucket());

        S3ObjectStorageService s3 = s3Provider.getIfAvailable();
        if (s3 == null) {
            useLocal("storage.type=s3 但对象存储组件未注册");
            return;
        }

        boolean connected;
        try {
            connected = s3.checkConnection();
        } catch (Exception e) {
            connected = false;
            log.warn("[存储] 对象存储连接检查异常: {}", e.getClass().getSimpleName() + ": " + e.getMessage(), e);
        }

        if (connected) {
            this.delegate = s3;
            this.effectiveType = TYPE_S3;
            log.info("[存储] 对象存储连接成功，当前使用对象存储: type=s3, endpoint={}, bucket={}",
                    s3Config.getEndpoint(), s3Config.getBucket());
            log.info("[存储] 当前存储类型: 对象存储 (type=s3)");
        } else {
            useLocal("对象存储连接失败: " + s3.lastError());
        }
    }

    private void useLocal(String reason) {
        this.delegate = local;
        this.effectiveType = TYPE_LOCAL;
        log.warn("[存储] {}，已降级为本地存储: type=local, dir={}", reason, local.rootPath());
        log.info("[存储] 当前存储类型: 本地 (type=local)");
    }

    /**
     * 当前生效的存储类型：local 或 s3。
     */
    public String effectiveType() {
        return effectiveType;
    }

    @Override
    public void put(String key, MultipartFile file) throws IOException {
        delegate.put(key, file);
    }

    @Override
    public void put(String key, InputStream stream, long size, String contentType) throws IOException {
        delegate.put(key, stream, size, contentType);
    }

    @Override
    public StoredObject get(String key) throws IOException {
        return delegate.get(key);
    }

    @Override
    public long size(String key) throws IOException {
        return delegate.size(key);
    }

    @Override
    public StoredObject get(String key, long start, long endInclusive) throws IOException {
        return delegate.get(key, start, endInclusive);
    }

    @Override
    public boolean exists(String key) {
        return delegate.exists(key);
    }

    @Override
    public void delete(String key) throws IOException {
        delegate.delete(key);
    }
}
