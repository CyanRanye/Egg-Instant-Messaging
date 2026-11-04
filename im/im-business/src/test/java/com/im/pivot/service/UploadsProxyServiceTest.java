package com.im.pivot.service;

import com.im.pivot.service.impl.UploadsProxyServiceImpl;

import com.im.pivot.storage.LocalObjectStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * /uploads/** 回源：无 Range 回 200 并声明 Accept-Ranges；有 Range 回 206 + Content-Range；
 * 区间越界回 416；语法不支持的多段 Range 退化为整份。
 *
 * <p>这里用真实的本地存储实现跑，覆盖从解析到读流输出的完整链路。</p>
 */
class UploadsProxyServiceTest {

    private static final byte[] CONTENT = "0123456789".getBytes(StandardCharsets.UTF_8);
    private static final String URI = "/uploads/chat-mp4/video_1.mp4";

    @TempDir
    Path tempDir;

    private UploadsProxyService proxy;

    @BeforeEach
    void setUp() throws Exception {
        LocalObjectStorageService storage = new LocalObjectStorageService(tempDir.toString());
        storage.put("chat-mp4/video_1.mp4",
                new MockMultipartFile("file", "video_1.mp4", "video/mp4", CONTENT));
        proxy = new UploadsProxyServiceImpl(storage);
    }

    @Test
    void fullRequestAdvertisesRangeSupport() throws Exception {
        ResponseEntity<Resource> response = proxy.serve(URI);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("bytes", response.getHeaders().getFirst(HttpHeaders.ACCEPT_RANGES));
        assertEquals(CONTENT.length, response.getHeaders().getContentLength());
        assertArrayEquals(CONTENT, body(response));
    }

    @Test
    void closedRangeReturnsPartialContent() throws Exception {
        ResponseEntity<Resource> response = proxy.serve(URI, "bytes=2-5");

        assertEquals(HttpStatus.PARTIAL_CONTENT, response.getStatusCode());
        assertEquals("bytes 2-5/10", response.getHeaders().getFirst(HttpHeaders.CONTENT_RANGE));
        assertEquals(4, response.getHeaders().getContentLength());
        assertEquals("bytes", response.getHeaders().getFirst(HttpHeaders.ACCEPT_RANGES));
        assertArrayEquals("2345".getBytes(StandardCharsets.UTF_8), body(response));
    }

    @Test
    void openEndedRangeReturnsTail() throws Exception {
        ResponseEntity<Resource> response = proxy.serve(URI, "bytes=6-");

        assertEquals(HttpStatus.PARTIAL_CONTENT, response.getStatusCode());
        assertEquals("bytes 6-9/10", response.getHeaders().getFirst(HttpHeaders.CONTENT_RANGE));
        assertArrayEquals("6789".getBytes(StandardCharsets.UTF_8), body(response));
    }

    @Test
    void suffixRangeReturnsLastBytes() throws Exception {
        ResponseEntity<Resource> response = proxy.serve(URI, "bytes=-3");

        assertEquals(HttpStatus.PARTIAL_CONTENT, response.getStatusCode());
        assertEquals("bytes 7-9/10", response.getHeaders().getFirst(HttpHeaders.CONTENT_RANGE));
        assertArrayEquals("789".getBytes(StandardCharsets.UTF_8), body(response));
    }

    @Test
    void rangeBeyondEndReturns416WithTotalSize() {
        ResponseEntity<Resource> response = proxy.serve(URI, "bytes=99-200");

        assertEquals(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE, response.getStatusCode());
        assertEquals("bytes */10", response.getHeaders().getFirst(HttpHeaders.CONTENT_RANGE));
    }

    @Test
    void multipleRangesFallBackToFullContent() throws Exception {
        ResponseEntity<Resource> response = proxy.serve(URI, "bytes=0-1,4-5");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertArrayEquals(CONTENT, body(response));
    }

    @Test
    void unknownUnitFallsBackToFullContent() throws Exception {
        ResponseEntity<Resource> response = proxy.serve(URI, "items=0-1");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertArrayEquals(CONTENT, body(response));
    }

    @Test
    void privateKeyIsStillHidden() {
        ResponseEntity<Resource> response = proxy.serve("/uploads/wj/a.zip", "bytes=0-1");

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }

    @Test
    void missingObjectReturns404() {
        ResponseEntity<Resource> response = proxy.serve("/uploads/chat-mp4/none.mp4", "bytes=0-1");

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }

    @Test
    void mediaTypeIsKeptForPartialContent() {
        ResponseEntity<Resource> response = proxy.serve(URI, "bytes=0-1");

        assertNotNull(response.getHeaders().getContentType());
        assertTrue(response.getHeaders().getContentType().toString().startsWith("video/"));
    }

    private static byte[] body(ResponseEntity<Resource> response) throws IOException {
        return response.getBody().getInputStream().readAllBytes();
    }
}

