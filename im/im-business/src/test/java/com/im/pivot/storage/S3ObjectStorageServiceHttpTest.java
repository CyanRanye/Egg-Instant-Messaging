package com.im.pivot.storage;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 用一个本地 HTTP Server 模拟 S3 端点，验证上传不依赖 mark/reset，
 * 以及分片读取确实带着 Range 头、只回传区间字节。
 */
class S3ObjectStorageServiceHttpTest {

    /** 模拟对象内容，GET/HEAD 都以此为准 */
    private static final byte[] STORED_CONTENT = "0123456789".getBytes(StandardCharsets.UTF_8);

    private HttpServer server;
    private S3ObjectStorageService storage;
    private final AtomicReference<byte[]> receivedBody = new AtomicReference<>();
    private final AtomicReference<String> receivedRange = new AtomicReference<>();

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String method = exchange.getRequestMethod();
            if ("PUT".equalsIgnoreCase(method)) {
                receivedBody.set(exchange.getRequestBody().readAllBytes());
                exchange.getResponseHeaders().add("ETag", "\"test-etag\"");
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
                return;
            }
            if ("HEAD".equalsIgnoreCase(method)) {
                exchange.getResponseHeaders().add("Content-Type", "video/mp4");
                exchange.getResponseHeaders().add("Content-Length", String.valueOf(STORED_CONTENT.length));
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
                return;
            }

            String range = exchange.getRequestHeaders().getFirst("Range");
            receivedRange.set(range);
            int start = 0;
            int end = STORED_CONTENT.length - 1;
            if (range != null && range.startsWith("bytes=")) {
                String[] parts = range.substring("bytes=".length()).split("-");
                start = Integer.parseInt(parts[0]);
                if (parts.length > 1 && !parts[1].isEmpty()) {
                    end = Math.min(Integer.parseInt(parts[1]), STORED_CONTENT.length - 1);
                }
            }
            byte[] body = Arrays.copyOfRange(STORED_CONTENT, start, end + 1);
            exchange.getResponseHeaders().add("Content-Type", "video/mp4");
            if (range != null) {
                exchange.getResponseHeaders().add("Content-Range",
                        "bytes " + start + "-" + end + "/" + STORED_CONTENT.length);
            }
            exchange.sendResponseHeaders(range != null ? 206 : 200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        StorageProperties properties = new StorageProperties();
        properties.setType("s3");
        properties.getS3().setEndpoint("http://127.0.0.1:" + server.getAddress().getPort());
        properties.getS3().setAccessKey("test-access-key");
        properties.getS3().setSecretKey("test-secret-key");
        properties.getS3().setBucket("eim-test");
        properties.getS3().setAutoCreateBucket(false);

        storage = new S3ObjectStorageService(properties);
        storage.init();
    }

    @AfterEach
    void stopServer() {
        if (storage != null) {
            storage.close();
        }
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void uploadsMultipartFileWithNonMarkableStream() throws Exception {
        byte[] content = "hello-seaweedfs".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile file = new MockMultipartFile(
                "file", "a.txt", "text/plain", content) {
            @Override
            public InputStream getInputStream() throws IOException {
                return new FilterInputStream(super.getInputStream()) {
                    @Override
                    public boolean markSupported() {
                        return false;
                    }
                };
            }
        };

        storage.put("chat-images/a.txt", file);

        assertArrayEquals(content, receivedBody.get());
    }

    @Test
    void rangeReadSendsRangeHeaderAndReturnsOnlyThatSlice() throws Exception {
        try (StoredObject object = storage.get("chat-mp4/a.mp4", 2, 5)) {
            assertEquals(4, object.size());
            assertArrayEquals("2345".getBytes(StandardCharsets.UTF_8), object.stream().readAllBytes());
        }
        assertEquals("bytes=2-5", receivedRange.get());
    }

    @Test
    void sizeUsesHeadRequest() throws Exception {
        assertEquals(STORED_CONTENT.length, storage.size("chat-mp4/a.mp4"));
    }
}
