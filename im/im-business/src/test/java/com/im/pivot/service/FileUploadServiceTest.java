package com.im.pivot.service;

import com.im.pivot.service.impl.FileUploadServiceImpl;
import com.im.pivot.storage.ObjectStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 上传链路的内容校验：扩展名与真实魔数不一致时必须拒绝，且不能落对象存储。
 */
class FileUploadServiceTest {

    /** PNG 头（IHDR 开头即可，本层只做头部判定） */
    private static final byte[] PNG = {
            (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R'};
    private static final byte[] JPEG = {
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10, 'J', 'F', 'I', 'F'};
    private static final byte[] MP3 = {'I', 'D', '3', 3, 0, 0, 0, 0, 0, 0};
    private static final byte[] MP4 = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};
    private static final byte[] MOV = {0, 0, 0, 0x14, 'f', 't', 'y', 'p', 'q', 't', ' ', ' '};
    private static final byte[] EXE = {'M', 'Z', (byte) 0x90, 0x00, 0x03, 0x00};

    private ObjectStorageService storage;
    private FileUploadService service;

    @BeforeEach
    void setUp() {
        storage = mock(ObjectStorageService.class);
        service = new FileUploadServiceImpl(storage);
    }

    @Test
    void acceptsRealPngImage() throws Exception {
        FileUploadService.ChatUploadResult result = service.uploadChatImage(
                new MockMultipartFile("file", "a.png", "image/png", PNG));

        assertTrue(result.success());
        assertTrue(result.path().startsWith("chat-images/img_"));
        assertTrue(result.path().endsWith(".png"));
        verify(storage).put(anyString(), any(MultipartFile.class));
    }

    @Test
    void acceptsRealJpegImage() {
        FileUploadService.ChatUploadResult result = service.uploadChatImage(
                new MockMultipartFile("file", "a.JPG", "image/jpeg", JPEG));

        assertTrue(result.success());
        assertTrue(result.path().endsWith(".jpg"));
    }

    @Test
    void rejectsExecutableRenamedToPng() throws Exception {
        FileUploadService.ChatUploadResult result = service.uploadChatImage(
                new MockMultipartFile("file", "a.png", "image/png", EXE));

        assertFalse(result.success());
        assertTrue(result.error().contains("可执行"));
        verify(storage, never()).put(anyString(), any(MultipartFile.class));
    }

    @Test
    void rejectsContentThatDoesNotMatchExtension() {
        FileUploadService.ChatUploadResult result = service.uploadChatImage(
                new MockMultipartFile("file", "a.jpg", "image/jpeg", PNG));

        assertFalse(result.success());
        assertTrue(result.error().contains("不符"));
    }

    @Test
    void rejectsUnknownContentDisguisedAsImage() {
        FileUploadService.ChatUploadResult result = service.uploadChatImage(
                new MockMultipartFile("file", "a.png", "image/png",
                        "<html><script>alert(1)</script></html>".getBytes()));

        assertFalse(result.success());
        assertTrue(result.error().contains("无法识别"));
    }

    @Test
    void acceptsRealMp3Voice() {
        FileUploadService.ChatUploadResult result = service.uploadChatVoice(
                new MockMultipartFile("file", "voice.mp3", "audio/mpeg", MP3));

        assertTrue(result.success());
        assertTrue(result.path().startsWith("chat-mp3/voice_"));
        assertTrue(result.path().endsWith(".mp3"));
    }

    @Test
    void acceptsM4aVoiceFromApp() throws Exception {
        // App 端 MediaCodec AAC 录音：ISO BMFF 容器，扩展名 .m4a
        FileUploadService.ChatUploadResult result = service.uploadChatVoice(
                new MockMultipartFile("file", "voice.m4a", "audio/mp4", MP4));

        assertTrue(result.success());
        assertTrue(result.path().startsWith("chat-mp3/voice_"));
        assertTrue(result.path().endsWith(".m4a"));
        verify(storage).put(anyString(), any(MultipartFile.class));
    }

    @Test
    void rejectsMp4RenamedToMp3() {
        // 扩展名与真实容器必须一致：mp4 内容改名 .mp3 依旧拒绝
        FileUploadService.ChatUploadResult result = service.uploadChatVoice(
                new MockMultipartFile("file", "voice.mp3", "audio/mpeg", MP4));

        assertFalse(result.success());
        assertTrue(result.error().contains("不符"));
    }

    @Test
    void rejectsMp3RenamedToM4a() throws Exception {
        FileUploadService.ChatUploadResult result = service.uploadChatVoice(
                new MockMultipartFile("file", "voice.m4a", "audio/mp4", MP3));

        assertFalse(result.success());
        assertTrue(result.error().contains("不符"));
        verify(storage, never()).put(anyString(), any(MultipartFile.class));
    }

    @Test
    void acceptsRealMp4Video() {
        FileUploadService.ChatUploadResult result = service.uploadChatVideo(
                new MockMultipartFile("file", "clip.mp4", "video/mp4", MP4));

        assertTrue(result.success());
        assertTrue(result.path().startsWith("chat-mp4/video_"));
    }

    @Test
    void rejectsQuickTimeRenamedToMp4() {
        FileUploadService.ChatUploadResult result = service.uploadChatVideo(
                new MockMultipartFile("file", "clip.mp4", "video/mp4", MOV));

        assertFalse(result.success());
        assertTrue(result.error().contains("MOV"));
    }

    @Test
    void rejectsExecutableRenamedToMp4() throws Exception {
        FileUploadService.ChatUploadResult result = service.uploadChatVideo(
                new MockMultipartFile("file", "clip.mp4", "video/mp4", EXE));

        assertFalse(result.success());
        assertTrue(result.error().contains("可执行"));
        verify(storage, never()).put(anyString(), any(MultipartFile.class));
    }
}
