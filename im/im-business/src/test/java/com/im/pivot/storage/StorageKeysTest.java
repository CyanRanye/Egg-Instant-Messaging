package com.im.pivot.storage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StorageKeysTest {

    @Test
    void safeNameKeepsOnlyBasename() {
        assertEquals("a.png", StorageKeys.safeName("../../a.png"));
        assertEquals("a.png", StorageKeys.safeName("C:/tmp/a.png"));
        assertEquals("file", StorageKeys.safeName(null));
        assertEquals("file", StorageKeys.safeName("  "));
    }

    @Test
    void toKeyHandlesLegacyAbsolutePaths() {
        assertEquals("wj/a.zip", StorageKeys.toKey("/app/uploads/wj/a.zip"));
        assertEquals("wj/a.zip", StorageKeys.toKey("C:/app/uploads/wj/a.zip"));
        assertEquals("wj/a.zip", StorageKeys.toKey("uploads/wj/a.zip"));
        assertEquals("wj/a.zip", StorageKeys.toKey("wj/a.zip"));
        assertEquals("", StorageKeys.toKey(null));
    }

    @Test
    void rejectsTraversalAndAbsoluteKeys() {
        assertFalse(StorageKeys.isValidKey(null));
        assertFalse(StorageKeys.isValidKey(""));
        assertFalse(StorageKeys.isValidKey("/etc/passwd"));
        assertFalse(StorageKeys.isValidKey("../a.png"));
        assertFalse(StorageKeys.isValidKey("post/../a.png"));
        assertTrue(StorageKeys.isValidKey("post/a.png"));
        assertTrue(StorageKeys.isValidKey("a.png"));
    }

    @Test
    void guessesContentTypeFromKey() {
        assertEquals("image/png", StorageKeys.contentType("chat-images/a.png"));
        assertEquals("application/octet-stream", StorageKeys.contentType("no-extension"));
    }
}
