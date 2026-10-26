package com.im.pivot.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalObjectStorageServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void putGetDeleteRoundTrip() throws Exception {
        LocalObjectStorageService storage = new LocalObjectStorageService(tempDir.toString());
        MockMultipartFile file = new MockMultipartFile(
                "file", "测试.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8));

        storage.put("chat-images/测试.txt", file);

        assertTrue(storage.exists("chat-images/测试.txt"));
        try (StoredObject object = storage.get("chat-images/测试.txt")) {
            assertEquals(5, object.size());
            assertEquals("hello", new String(object.stream().readAllBytes(), StandardCharsets.UTF_8));
        }

        storage.delete("chat-images/测试.txt");
        assertFalse(storage.exists("chat-images/测试.txt"));
    }

    @Test
    void missingObjectThrows() {
        LocalObjectStorageService storage = new LocalObjectStorageService(tempDir.toString());
        assertThrows(StorageObjectNotFoundException.class, () -> storage.get("not-exists.png"));
    }

    @Test
    void rejectsPathTraversal() {
        LocalObjectStorageService storage = new LocalObjectStorageService(tempDir.toString());
        MockMultipartFile file = new MockMultipartFile(
                "file", "a.txt", "text/plain", new byte[]{1});
        assertThrows(IllegalArgumentException.class, () -> storage.put("../a.txt", file));
    }
}
