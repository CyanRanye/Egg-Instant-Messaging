package com.im.pivot.service;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 魔数判定：真实类型以内容为准，可执行特征优先于媒体规则。
 */
class FileSignatureValidatorTest {

    @Test
    void detectsImages() {
        assertEquals(FileSignatureValidator.FileType.JPEG, detect(0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10));
        assertEquals(FileSignatureValidator.FileType.PNG,
                detect(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A));
        assertEquals(FileSignatureValidator.FileType.GIF, detect('G', 'I', 'F', '8', '9', 'a'));
        assertEquals(FileSignatureValidator.FileType.WEBP,
                detect('R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'));
        assertEquals(FileSignatureValidator.FileType.BMP, detect('B', 'M', 0, 0));
    }

    @Test
    void detectsAudioAndVideo() {
        assertEquals(FileSignatureValidator.FileType.MP3, detect('I', 'D', '3', 3, 0));
        // MPEG-1 Layer3 帧同步：FF FB
        assertEquals(FileSignatureValidator.FileType.MP3, detect(0xFF, 0xFB, 0x90, 0x00));
        // ftyp isom → mp4
        assertEquals(FileSignatureValidator.FileType.MP4,
                detect(0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'));
        // ftyp qt → QuickTime，按需求单独拒绝
        assertEquals(FileSignatureValidator.FileType.QUICKTIME,
                detect(0, 0, 0, 0x14, 'f', 't', 'y', 'p', 'q', 't', ' ', ' '));
    }

    @Test
    void detectsZipVariants() {
        assertEquals(FileSignatureValidator.FileType.ZIP, detect('P', 'K', 0x03, 0x04));
        assertEquals(FileSignatureValidator.FileType.ZIP, detect('P', 'K', 0x05, 0x06));
        assertEquals(FileSignatureValidator.FileType.ZIP, detect('P', 'K', 0x07, 0x08));
    }

    @Test
    void detectsExecutables() {
        assertEquals(FileSignatureValidator.FileType.WINDOWS_EXECUTABLE, detect('M', 'Z', 0x90, 0x00));
        assertEquals(FileSignatureValidator.FileType.LINUX_EXECUTABLE,
                detect(0x7F, 'E', 'L', 'F', 2, 1, 1, 0));
        assertEquals(FileSignatureValidator.FileType.JAVA_CLASS,
                detect(0xCA, 0xFE, 0xBA, 0xBE, 0, 0, 0, 52));
        assertEquals(FileSignatureValidator.FileType.MACHO_EXECUTABLE,
                detect(0xCF, 0xFA, 0xED, 0xFE, 7, 0, 0, 1));
        assertEquals(FileSignatureValidator.FileType.SCRIPT, detect('#', '!', '/', 'b', 'i', 'n'));
        assertEquals(FileSignatureValidator.FileType.OLE_DOCUMENT,
                detect(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1));
    }

    @Test
    void unknownAndEmptyAreNotExecutable() {
        assertEquals(FileSignatureValidator.FileType.UNKNOWN, detect());
        assertEquals(FileSignatureValidator.FileType.UNKNOWN, detect(0x00));
        assertFalse(FileSignatureValidator.isExecutable(FileSignatureValidator.FileType.UNKNOWN));
    }

    @Test
    void extensionMapping() {
        assertEquals(FileSignatureValidator.FileType.JPEG,
                FileSignatureValidator.typeOfExtension(".JPG"));
        assertEquals(FileSignatureValidator.FileType.JPEG,
                FileSignatureValidator.typeOfExtension("jpeg"));
        assertEquals(FileSignatureValidator.FileType.MP4,
                FileSignatureValidator.typeOfExtension(".Mp4"));
        assertNull(FileSignatureValidator.typeOfExtension(".exe"));
        assertNull(FileSignatureValidator.typeOfExtension(null));
        assertNull(FileSignatureValidator.typeOfExtension(""));
    }

    @Test
    void onlyImageTypesCountAsImage() {
        assertTrue(FileSignatureValidator.isImage(FileSignatureValidator.FileType.WEBP));
        assertFalse(FileSignatureValidator.isImage(FileSignatureValidator.FileType.MP4));
        assertFalse(FileSignatureValidator.isImage(FileSignatureValidator.FileType.ZIP));
    }

    @Test
    void sniffsMultipartFileContent() throws Exception {
        MockMultipartFile fake = new MockMultipartFile("file", "a.png", "image/png",
                new byte[]{(byte) 0x4D, (byte) 0x5A, (byte) 0x90, 0x00});
        assertEquals(FileSignatureValidator.FileType.WINDOWS_EXECUTABLE,
                FileSignatureValidator.sniff(fake));

        MockMultipartFile empty = new MockMultipartFile("file", "a.png", "image/png", new byte[0]);
        assertEquals(FileSignatureValidator.FileType.UNKNOWN,
                FileSignatureValidator.sniff(empty));
    }

    private static FileSignatureValidator.FileType detect(int... bytes) {
        byte[] head = new byte[32];
        byte[] raw = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
            raw[i] = (byte) bytes[i];
        }
        System.arraycopy(raw, 0, head, 0, raw.length);
        return FileSignatureValidator.detect(head, raw.length);
    }
}
