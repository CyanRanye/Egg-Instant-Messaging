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
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/**
 * 用一个本地 HTTP Server 模拟 S3 端点，验证上传不再依赖 mark/reset。
 */
class S3ObjectStorageServiceHttpTest {

    private HttpServer server;
    private S3ObjectStorageService storage;
    private final AtomicReference<byte[]> receivedBody = new AtomicReference<>();

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            receivedBody.set(exchange.getRequestBody().readAllBytes());
            exchange.getResponseHeaders().add("ETag", "\"test-etag\"");
            exchange.sendResponseHeaders(200, -1);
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
}
