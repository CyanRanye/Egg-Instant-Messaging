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
    void sizeReportsObjectLength() throws Exception {
        LocalObjectStorageService storage = new LocalObjectStorageService(tempDir.toString());
        storage.put("chat-mp4/a.mp4", new MockMultipartFile(
                "file", "a.mp4", "video/mp4", "0123456789".getBytes(StandardCharsets.UTF_8)));

        assertEquals(10, storage.size("chat-mp4/a.mp4"));
        assertThrows(StorageObjectNotFoundException.class, () -> storage.size("not-exists.mp4"));
    }

    @Test
    void rangeReadReturnsRequestedSlice() throws Exception {
        LocalObjectStorageService storage = new LocalObjectStorageService(tempDir.toString());
        storage.put("chat-mp4/a.mp4", new MockMultipartFile(
                "file", "a.mp4", "video/mp4", "0123456789".getBytes(StandardCharsets.UTF_8)));

        try (StoredObject object = storage.get("chat-mp4/a.mp4", 3, 6)) {
            assertEquals(4, object.size());
            assertEquals("3456", new String(object.stream().readAllBytes(), StandardCharsets.UTF_8));
        }
        // 尾部越界按对象长度截断
        try (StoredObject object = storage.get("chat-mp4/a.mp4", 8, 99)) {
            assertEquals(2, object.size());
            assertEquals("89", new String(object.stream().readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void rangeReadRejectsOutOfBounds() throws Exception {
        LocalObjectStorageService storage = new LocalObjectStorageService(tempDir.toString());
        storage.put("chat-mp4/a.mp4", new MockMultipartFile(
                "file", "a.mp4", "video/mp4", "0123456789".getBytes(StandardCharsets.UTF_8)));

        assertThrows(IllegalArgumentException.class, () -> storage.get("chat-mp4/a.mp4", 10, 12));
        assertThrows(IllegalArgumentException.class, () -> storage.get("chat-mp4/a.mp4", 5, 4));
        assertThrows(StorageObjectNotFoundException.class,
                () -> storage.get("chat-mp4/none.mp4", 0, 1));
    }

    @Test
    void rejectsPathTraversal() {
        LocalObjectStorageService storage = new LocalObjectStorageService(tempDir.toString());
        MockMultipartFile file = new MockMultipartFile(
                "file", "a.txt", "text/plain", new byte[]{1});
        assertThrows(IllegalArgumentException.class, () -> storage.put("../a.txt", file));
    }
}
