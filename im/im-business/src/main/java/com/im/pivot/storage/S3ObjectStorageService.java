package com.im.pivot.storage;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.CommonPrefix;
import software.amazon.awssdk.services.s3.model.Delete;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * S3 协议对象存储实现（SeaweedFS / RustFS / MinIO / Garage 等）。
 * 使用 path-style 访问，适配自建对象存储。
 */
@Service
@ConditionalOnProperty(prefix = "storage", name = "type", havingValue = "s3")
public class S3ObjectStorageService implements ObjectStorageService {

    private static final Logger log = LoggerFactory.getLogger(S3ObjectStorageService.class);

    private final StorageProperties properties;
    private S3Client client;
    private volatile String lastError = "未初始化";

    public S3ObjectStorageService(StorageProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void init() {
        StorageProperties.S3 s3 = properties.getS3();
        if (isBlank(s3.getEndpoint())) {
            lastError = "未配置 storage.s3.endpoint";
            log.warn("[存储] 对象存储初始化跳过: {}", lastError);
            return;
        }
        if (isBlank(s3.getAccessKey()) || isBlank(s3.getSecretKey())) {
            lastError = "未配置 storage.s3.access-key / secret-key";
            log.warn("[存储] 对象存储初始化跳过: {}", lastError);
            return;
        }
        if (isBlank(s3.getBucket())) {
            lastError = "未配置 storage.s3.bucket";
            log.warn("[存储] 对象存储初始化跳过: {}", lastError);
            return;
        }

        try {
            this.client = S3Client.builder()
                    .endpointOverride(URI.create(s3.getEndpoint()))
                    .region(Region.of(s3.getRegion()))
                    .credentialsProvider(StaticCredentialsProvider.create(
                            AwsBasicCredentials.create(s3.getAccessKey(), s3.getSecretKey())))
                    .forcePathStyle(s3.isPathStyle())
                    // 自建 S3 存储通常不支持 aws-chunked，关闭后改走标准 checksum。
                    // 注意：校验和策略只在 client 级配置，不能同时设置 S3Configuration.checksumValidationEnabled，
                    // 否则 AWS SDK 会抛 "Checksum behavior has been configured on both ..."。
                    .serviceConfiguration(S3Configuration.builder()
                            .chunkedEncodingEnabled(false)
                            .build())
                    .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                    .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                    // 大文件（500MB ZIP）上传/下载需要更长的 socket 超时
                    .httpClientBuilder(UrlConnectionHttpClient.builder()
                            .connectionTimeout(Duration.ofSeconds(5))
                            .socketTimeout(Duration.ofMinutes(5)))
                    .build();
            log.info("[存储] 对象存储客户端已初始化: endpoint={}, bucket={}",
                    s3.getEndpoint(), s3.getBucket());
        } catch (Exception e) {
            this.client = null;
            this.lastError = describe(e);
            log.warn("[存储] 对象存储客户端初始化失败: {}", lastError, e);
        }
    }

    /**
     * 启动时检查对象存储是否可用（含桶不存在时自动创建）。
     *
     * @return true 表示可以正常读写对象存储
     */
    public boolean checkConnection() {
        if (client == null) {
            return false;
        }
        StorageProperties.S3 s3 = properties.getS3();
        try {
            client.headBucket(b -> b.bucket(s3.getBucket()));
            lastError = null;
            return true;
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                if (s3.isAutoCreateBucket()) {
                    try {
                        client.createBucket(b -> b.bucket(s3.getBucket()));
                        lastError = null;
                        log.info("[存储] 对象存储桶不存在，已自动创建: {}", s3.getBucket());
                        return true;
                    } catch (Exception createError) {
                        lastError = "创建桶失败: " + describe(createError);
                        return false;
                    }
                }
                lastError = "桶不存在: " + s3.getBucket();
                return false;
            }
            lastError = "HTTP " + e.statusCode() + " " + describe(e);
            return false;
        } catch (Exception e) {
            lastError = describe(e);
            return false;
        }
    }

    /**
     * S3 客户端是否创建成功（用于启动诊断和测试）。
     * 注意：客户端创建成功不代表对象存储一定可达，可达性由 {@link #checkConnection()} 判断。
     */
    public boolean isClientReady() {
        return client != null;
    }

    /**
     * 最近一次检查/操作失败原因，供启动日志展示。
     */
    public String lastError() {
        return lastError == null ? "无" : lastError;
    }

    @Override
    public void put(String key, MultipartFile file) throws IOException {
        requireValidKey(key);
        String contentType = isBlank(file.getContentType())
                ? StorageKeys.contentType(key)
                : file.getContentType();

        // AWS SDK 在签名/重试时可能会多次申请输入流。
        // 这里每次都用 MultipartFile 重新打开流，避免
        // "Content input stream does not support mark/reset" 错误。
        RequestBody body = RequestBody.fromContentProvider(
                () -> {
                    try {
                        return file.getInputStream();
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                },
                file.getSize(),
                contentType);

        client().putObject(PutObjectRequest.builder()
                        .bucket(properties.getS3().getBucket())
                        .key(key)
                        .contentType(contentType)
                        .contentLength(file.getSize())
                        .build(),
                body);
    }

    @Override
    public void put(String key, InputStream stream, long size, String contentType) throws IOException {
        requireValidKey(key);

        // 任意 InputStream 不一定可重复读取，先落临时文件，保证 SDK 可以重试
        Path tempFile = Files.createTempFile("eim-s3-", ".tmp");
        try {
            Files.copy(stream, tempFile, StandardCopyOption.REPLACE_EXISTING);
            String finalContentType = isBlank(contentType)
                    ? StorageKeys.contentType(key)
                    : contentType;
            client().putObject(PutObjectRequest.builder()
                            .bucket(properties.getS3().getBucket())
                            .key(key)
                            .contentType(finalContentType)
                            .contentLength(Files.size(tempFile))
                            .build(),
                    RequestBody.fromFile(tempFile));
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    @Override
    public StoredObject get(String key) throws IOException {
        requireValidKey(key);
        try {
            ResponseInputStream<GetObjectResponse> in = client().getObject(GetObjectRequest.builder()
                    .bucket(properties.getS3().getBucket())
                    .key(key)
                    .build());
            GetObjectResponse response = in.response();
            long size = response.contentLength() != null ? response.contentLength() : -1;
            return new StoredObject(in, size, response.contentType(), key);
        } catch (NoSuchKeyException e) {
            throw new StorageObjectNotFoundException(key, e);
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                throw new StorageObjectNotFoundException(key, e);
            }
            throw e;
        }
    }

    @Override
    public long size(String key) throws IOException {
        requireValidKey(key);
        try {
            HeadObjectResponse response = client().headObject(HeadObjectRequest.builder()
                    .bucket(properties.getS3().getBucket())
                    .key(key)
                    .build());
            return response.contentLength() != null ? response.contentLength() : -1;
        } catch (NoSuchKeyException e) {
            throw new StorageObjectNotFoundException(key, e);
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                throw new StorageObjectNotFoundException(key, e);
            }
            throw e;
        }
    }

    /**
     * 用 S3 原生 Range 读取片段：对象存储只回传区间字节，
     * 不会因为播放器拖了一下进度条就把整段视频拉回来。
     */
    @Override
    public StoredObject get(String key, long start, long endInclusive) throws IOException {
        requireValidKey(key);
        if (start < 0 || endInclusive < start) {
            throw new IllegalArgumentException("非法的字节区间: " + start + "-" + endInclusive);
        }
        try {
            ResponseInputStream<GetObjectResponse> in = client().getObject(GetObjectRequest.builder()
                    .bucket(properties.getS3().getBucket())
                    .key(key)
                    .range("bytes=" + start + "-" + endInclusive)
                    .build());
            GetObjectResponse response = in.response();
            long size = response.contentLength() != null
                    ? response.contentLength() : endInclusive - start + 1;
            return new StoredObject(in, size, response.contentType(), key);
        } catch (NoSuchKeyException e) {
            throw new StorageObjectNotFoundException(key, e);
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                throw new StorageObjectNotFoundException(key, e);
            }
            throw e;
        }
    }

    @Override
    public boolean exists(String key) {
        requireValidKey(key);
        try {
            client().headObject(HeadObjectRequest.builder()
                    .bucket(properties.getS3().getBucket())
                    .key(key)
                    .build());
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return false;
            }
            throw e;
        }
    }

    @Override
    public void delete(String key) {
        requireValidKey(key);
        client().deleteObject(DeleteObjectRequest.builder()
                .bucket(properties.getS3().getBucket())
                .key(key)
                .build());
    }

    /**
     * 按目录列举：{@code delimiter="/"} 让对象存储把深层 key 折叠成公共前缀，
     * 返回的 folders 是子目录 key（以 / 结尾），files 是当前目录下的对象。
     */
    public OssListing list(String prefix, String continuationToken, int maxKeys) {
        requireValidPrefix(prefix);
        ListObjectsV2Request.Builder builder = ListObjectsV2Request.builder()
                .bucket(properties.getS3().getBucket())
                .prefix(prefix)
                .delimiter("/")
                .maxKeys(maxKeys);
        if (!isBlank(continuationToken)) {
            builder.continuationToken(continuationToken);
        }

        ListObjectsV2Response response = client().listObjectsV2(builder.build());
        List<String> folders = new ArrayList<>();
        for (CommonPrefix common : response.commonPrefixes()) {
            folders.add(common.prefix());
        }

        List<OssListing.OssEntry> files = new ArrayList<>();
        for (S3Object object : response.contents()) {
            String key = object.key();
            // 目录占位对象（以 / 结尾）不是可下载文件，跳过
            if (key.endsWith("/")) {
                continue;
            }
            files.add(new OssListing.OssEntry(
                    key,
                    StorageKeys.basename(key),
                    object.size() == null ? -1 : object.size(),
                    object.lastModified()));
        }

        String nextToken = Boolean.TRUE.equals(response.isTruncated())
                ? response.nextContinuationToken()
                : null;
        return new OssListing(properties.getS3().getBucket(), prefix,
                List.copyOf(folders), List.copyOf(files), nextToken);
    }

    /**
     * 新建文件夹：写入一个 0 字节、以 / 结尾的占位对象，
     * 这样列举时会被 delimiter 折叠成公共前缀。
     */
    public void createFolder(String key) {
        requireValidKey(key);
        if (!key.endsWith("/")) {
            throw new IllegalArgumentException("文件夹 key 必须以 / 结尾: " + key);
        }
        client().putObject(PutObjectRequest.builder()
                        .bucket(properties.getS3().getBucket())
                        .key(key)
                        .contentType("application/x-directory")
                        .contentLength(0L)
                        .build(),
                RequestBody.empty());
    }

    /**
     * 递归删除目录下的全部对象（含目录占位对象），返回删除数量。
     * 根前缀留空会清空整个桶，这里直接拒绝。
     */
    public int deletePrefix(String prefix) {
        requireValidPrefix(prefix);
        if (isBlank(prefix)) {
            throw new IllegalArgumentException("不允许删除整个存储桶");
        }

        List<String> keys = new ArrayList<>();
        String token = null;
        do {
            ListObjectsV2Request.Builder builder = ListObjectsV2Request.builder()
                    .bucket(properties.getS3().getBucket())
                    .prefix(prefix)
                    .maxKeys(1000);
            if (token != null) {
                builder.continuationToken(token);
            }
            ListObjectsV2Response response = client().listObjectsV2(builder.build());
            for (S3Object object : response.contents()) {
                keys.add(object.key());
            }
            token = Boolean.TRUE.equals(response.isTruncated())
                    ? response.nextContinuationToken()
                    : null;
        } while (token != null);

        // DeleteObjects 单次最多 1000 个 key，按批提交
        int deleted = 0;
        for (int i = 0; i < keys.size(); i += 1000) {
            List<ObjectIdentifier> batch = keys
                    .subList(i, Math.min(i + 1000, keys.size()))
                    .stream()
                    .map(key -> ObjectIdentifier.builder().key(key).build())
                    .toList();
            client().deleteObjects(DeleteObjectsRequest.builder()
                    .bucket(properties.getS3().getBucket())
                    .delete(Delete.builder().objects(batch).build())
                    .build());
            deleted += batch.size();
        }
        return deleted;
    }

    @PreDestroy
    void close() {
        if (client != null) {
            client.close();
        }
    }

    private S3Client client() {
        S3Client current = this.client;
        if (current == null) {
            throw new IllegalStateException("S3 客户端不可用: " + lastError());
        }
        return current;
    }

    private static void requireValidKey(String key) {
        if (!StorageKeys.isValidKey(key)) {
            throw new IllegalArgumentException("非法对象 key: " + key);
        }
    }

    /** 前缀可以为空（列举根目录），非空时与 key 一样禁止绝对路径和 ../ */
    private static void requireValidPrefix(String prefix) {
        if (!isBlank(prefix)) {
            requireValidKey(prefix);
        }
    }

    private static String describe(Throwable error) {
        if (error == null) {
            return "未知错误";
        }
        String message = error.getMessage();
        if (isBlank(message)) {
            return error.getClass().getSimpleName();
        }
        message = message.replace('\r', ' ').replace('\n', ' ').trim();
        if (message.length() > 240) {
            message = message.substring(0, 240) + "...";
        }
        return error.getClass().getSimpleName() + ": " + message;
    }

    private static boolean isBlank(String value) {
        return Objects.isNull(value) || value.isBlank();
    }
}
