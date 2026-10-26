package com.im.pivot.storage;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 对象存储配置。
 * <p>
 * 启动时由 {@link ResilientObjectStorageService} 检查 S3 连通性；
 * 连接失败会自动降级为 local，并在控制台打印当前生效的存储类型。
 *
 * <pre>
 * storage:
 *   type: local            # local: 继续写 uploads/ 本地目录；s3: 写 S3 兼容对象存储
 *   s3:
 *     endpoint: http://seaweedfs:8333
 *     access-key: ...
 *     secret-key: ...
 *     bucket: eim-uploads
 *     region: us-east-1
 *     path-style: true
 *     auto-create-bucket: true
 * </pre>
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "storage")
public class StorageProperties {

    /**
     * 存储类型：local（默认，兼容原有本地磁盘行为）或 s3（SeaweedFS/RustFS/MinIO 等）。
     */
    private String type = "local";

    private S3 s3 = new S3();

    @Getter
    @Setter
    public static class S3 {
        private String endpoint = "http://127.0.0.1:8333";
        private String accessKey = "";
        private String secretKey = "";
        private String bucket = "eim-uploads";
        private String region = "us-east-1";
        private boolean pathStyle = true;
        private boolean autoCreateBucket = true;
    }
}
