package com.im.pivot.service;

import com.im.pivot.entity.FileTransfer;
import com.im.pivot.repository.FileTransferRepository;
import com.im.pivot.service.impl.FileTransferServiceImpl;
import com.im.pivot.storage.ObjectStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ZIP 文件传输的内容校验。
 *
 * <p>原实现用 {@code !mimeAllowed && !endsWithZip} 判断，等于"后缀是 zip 就无视类型、
 * 类型是 octet-stream 就无视后缀"，这里用测试把两个漏洞都钉住。</p>
 */
class FileTransferServiceTest {

    private static final byte[] ZIP = {'P', 'K', 0x03, 0x04, 0x14, 0x00, 0x00, 0x00};
    private static final byte[] EMPTY_ZIP = {'P', 'K', 0x05, 0x06, 0, 0, 0, 0};
    private static final byte[] EXE = {'M', 'Z', (byte) 0x90, 0x00, 0x03, 0x00};

    private FileTransferRepository repository;
    private ObjectStorageService storage;
    private FileTransferService service;

    @BeforeEach
    void setUp() {
        repository = mock(FileTransferRepository.class);
        storage = mock(ObjectStorageService.class);
        when(repository.save(any(FileTransfer.class))).thenAnswer(invocation -> invocation.getArgument(0));
        service = new FileTransferServiceImpl(repository, storage, "500MB");
    }

    @Test
    void acceptsRealZip() throws Exception {
        FileTransfer saved = service.saveFileTransfer(
                new MockMultipartFile("file", "资料.zip", "application/zip", ZIP),
                "alice", "bob");

        assertTrue(saved.getFilePath().startsWith("wj/"));
        assertEquals("资料.zip", saved.getFileName());
        verify(storage).put(anyString(), any(MultipartFile.class));
    }

    @Test
    void acceptsEmptyZipArchive() {
        FileTransfer saved = service.saveFileTransfer(
                new MockMultipartFile("file", "empty.zip", "application/octet-stream", EMPTY_ZIP),
                "alice", "bob");

        assertEquals("empty.zip", saved.getFileName());
    }

    @Test
    void rejectsExecutableRenamedToZip() throws Exception {
        // octet-stream 声明不能绕过内容校验
        RuntimeException error = assertThrows(RuntimeException.class, () -> service.saveFileTransfer(
                new MockMultipartFile("file", "evil.zip", "application/octet-stream", EXE),
                "alice", "bob"));

        assertTrue(error.getMessage().contains("可执行"));
        verify(storage, never()).put(anyString(), any(MultipartFile.class));
    }

    @Test
    void rejectsNonZipExtensionEvenWithZipMime() {
        RuntimeException error = assertThrows(RuntimeException.class, () -> service.saveFileTransfer(
                new MockMultipartFile("file", "evil.exe", "application/zip", ZIP),
                "alice", "bob"));

        assertTrue(error.getMessage().contains("只允许上传ZIP文件"));
    }

    @Test
    void rejectsHtmlDeclaredAsZip() {
        RuntimeException error = assertThrows(RuntimeException.class, () -> service.saveFileTransfer(
                new MockMultipartFile("file", "evil.zip", "text/html", ZIP),
                "alice", "bob"));

        assertTrue(error.getMessage().contains("只允许上传ZIP文件"));
    }

    @Test
    void rejectsNonZipContentWithZipExtension() {
        RuntimeException error = assertThrows(RuntimeException.class, () -> service.saveFileTransfer(
                new MockMultipartFile("file", "fake.zip", "application/zip",
                        "not a zip at all".getBytes()),
                "alice", "bob"));

        assertTrue(error.getMessage().contains("不是有效的 ZIP"));
    }

    @Test
    void stripsPathFromFileName() {
        FileTransfer saved = service.saveFileTransfer(
                new MockMultipartFile("file", "../../etc/evil.zip", "application/zip", ZIP),
                "alice", "bob");

        assertEquals("evil.zip", saved.getFileName());
    }
}
