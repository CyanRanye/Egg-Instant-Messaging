package com.im.pivot.storage;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class ResilientObjectStorageServiceTest {

    @TempDir
    Path tempDir;

    private Logger logger;
    private ListAppender<ILoggingEvent> logAppender;

    @BeforeEach
    void attachLogAppender() {
        logger = (Logger) LoggerFactory.getLogger(ResilientObjectStorageService.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        logger.addAppender(logAppender);
    }

    @AfterEach
    void detachLogAppender() {
        logger.detachAppender(logAppender);
        logAppender.stop();
    }

    private String logs() {
        return logAppender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .collect(Collectors.joining("\n"));
    }

    @Test
    void localModeUsesLocalStorage() throws Exception {
        LocalObjectStorageService local = new LocalObjectStorageService(tempDir.toString());
        ObjectProvider<S3ObjectStorageService> provider = mock(ObjectProvider.class);

        StorageProperties properties = new StorageProperties();
        properties.setType("local");

        ResilientObjectStorageService storage = new ResilientObjectStorageService(local, provider, properties);
        storage.init();

        assertEquals("local", storage.effectiveType());
        assertTrue(logs().contains("对象存储未启用"));
        assertTrue(logs().contains("当前存储类型: 本地 (type=local)"));

        MockMultipartFile file = new MockMultipartFile(
                "file", "a.txt", "text/plain", new byte[]{1, 2});
        storage.put("local/a.txt", file);

        assertTrue(storage.exists("local/a.txt"));
        verifyNoInteractions(provider);
    }

    @Test
    void s3ConnectionFailureFallsBackToLocalStorage() throws Exception {
        LocalObjectStorageService local = new LocalObjectStorageService(tempDir.toString());
        S3ObjectStorageService s3 = mock(S3ObjectStorageService.class);
        when(s3.checkConnection()).thenReturn(false);
        when(s3.lastError()).thenReturn("connection refused");

        ObjectProvider<S3ObjectStorageService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(s3);

        StorageProperties properties = new StorageProperties();
        properties.setType("s3");
        properties.getS3().setEndpoint("http://127.0.0.1:1");
        properties.getS3().setBucket("eim-uploads");

        ResilientObjectStorageService storage = new ResilientObjectStorageService(local, provider, properties);
        storage.init();

        assertEquals("local", storage.effectiveType());
        assertTrue(logs().contains("对象存储连接失败"));
        assertTrue(logs().contains("当前存储类型: 本地 (type=local)"));

        MockMultipartFile file = new MockMultipartFile(
                "file", "a.txt", "text/plain", new byte[]{1});
        storage.put("fallback/a.txt", file);

        assertTrue(storage.exists("fallback/a.txt"));
        verify(s3, never()).put(anyString(), any(MultipartFile.class));
    }

    @Test
    void s3ConnectionSuccessUsesObjectStorage() throws Exception {
        LocalObjectStorageService local = new LocalObjectStorageService(tempDir.toString());
        S3ObjectStorageService s3 = mock(S3ObjectStorageService.class);
        when(s3.checkConnection()).thenReturn(true);

        ObjectProvider<S3ObjectStorageService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(s3);

        StorageProperties properties = new StorageProperties();
        properties.setType("s3");
        properties.getS3().setEndpoint("http://127.0.0.1:8333");
        properties.getS3().setBucket("eim-uploads");

        ResilientObjectStorageService storage = new ResilientObjectStorageService(local, provider, properties);
        storage.init();

        assertEquals("s3", storage.effectiveType());
        assertTrue(logs().contains("对象存储连接成功"));
        assertTrue(logs().contains("当前存储类型: 对象存储 (type=s3)"));

        MockMultipartFile file = new MockMultipartFile(
                "file", "a.txt", "text/plain", new byte[]{1});
        storage.put("s3/a.txt", file);

        verify(s3).put("s3/a.txt", file);
    }
}
