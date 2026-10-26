package com.im.pivot.storage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class S3ObjectStorageServiceTest {

    @Test
    void unreachableEndpointIsReportedAsDisconnected() {
        StorageProperties properties = new StorageProperties();
        properties.setType("s3");
        properties.getS3().setEndpoint("http://127.0.0.1:1");
        properties.getS3().setAccessKey("test-access-key");
        properties.getS3().setSecretKey("test-secret-key");
        properties.getS3().setBucket("eim-test");

        S3ObjectStorageService storage = new S3ObjectStorageService(properties);
        storage.init();

        // 配置合法时客户端必须创建成功；连接失败应该是网络原因，而不是 checksum 配置冲突
        assertTrue(storage.isClientReady());
        assertFalse(storage.lastError().contains("Checksum"));

        assertFalse(storage.checkConnection());
        assertNotEquals("无", storage.lastError());
        storage.close();
    }

    @Test
    void missingCredentialsIsReportedAsDisconnected() {
        StorageProperties properties = new StorageProperties();
        properties.setType("s3");
        properties.getS3().setEndpoint("http://127.0.0.1:8333");
        properties.getS3().setAccessKey("");
        properties.getS3().setSecretKey("");

        S3ObjectStorageService storage = new S3ObjectStorageService(properties);
        storage.init();

        assertFalse(storage.isClientReady());
        assertFalse(storage.checkConnection());
        assertNotEquals("无", storage.lastError());
        storage.close();
    }
}
