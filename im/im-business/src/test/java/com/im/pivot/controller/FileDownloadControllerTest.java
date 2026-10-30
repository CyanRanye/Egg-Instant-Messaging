package com.im.pivot.controller;

import com.im.pivot.storage.LocalObjectStorageService;
import com.im.pivot.storage.ObjectStorageService;
import com.im.pivot.storage.StorageObjectNotFoundException;
import com.im.pivot.storage.StoredObject;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FileDownloadControllerTest {

    private static final String KEY = "EIM即时通讯平台.exe";

    private final ObjectStorageService storage = mock(ObjectStorageService.class);
    private final LocalObjectStorageService local = mock(LocalObjectStorageService.class);
    private final FileDownloadController controller = new FileDownloadController(storage, local);

    @Test
    void prefersObjectStorage() throws Exception {
        when(storage.get(KEY)).thenReturn(object(KEY, "from-oss"));

        ResponseEntity<Resource> response = controller.downloadFile();

        assertEquals(200, response.getStatusCode().value());
        assertEquals("from-oss", read(response.getBody()));
        verify(local, never()).get(anyString());
    }

    @Test
    void fallsBackToLocalWhenObjectMissing() throws Exception {
        when(storage.get(KEY)).thenThrow(new StorageObjectNotFoundException(KEY));
        when(local.get(KEY)).thenReturn(object(KEY, "from-local"));

        ResponseEntity<Resource> response = controller.downloadFile();

        assertEquals("from-local", read(response.getBody()));
        verify(local).get(KEY);
    }

    @Test
    void failsWhenObjectMissingEverywhere() throws Exception {
        when(storage.get(KEY)).thenThrow(new StorageObjectNotFoundException(KEY));
        when(local.get(KEY)).thenThrow(new StorageObjectNotFoundException(KEY));

        RuntimeException error = assertThrows(RuntimeException.class, controller::downloadFile);

        assertEquals("文件不存在或无法读取", error.getMessage());
    }

    @Test
    void fallsBackToLocalWhenObjectStorageFails() throws Exception {
        when(storage.get(KEY)).thenThrow(new IOException("s3 unavailable"));
        when(local.get(KEY)).thenReturn(object(KEY, "from-local"));

        ResponseEntity<Resource> response = controller.downloadFile();

        assertTrue(read(response.getBody()).contains("from-local"));
        verify(local).get(KEY);
    }

    private StoredObject object(String key, String content) {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        return new StoredObject(new ByteArrayInputStream(bytes), bytes.length,
                "application/octet-stream", key);
    }

    private String read(Resource resource) throws IOException {
        return new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }
}
