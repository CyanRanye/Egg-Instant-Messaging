package com.im.pivot.storage;

import org.springframework.core.io.Resource;

import java.io.IOException;
import java.io.InputStream;

/**
 * 从对象存储读取到的对象。stream 由调用方负责关闭（交给 Spring 输出时由 Resource 关闭）。
 */
public record StoredObject(InputStream stream, long size, String contentType, String key)
        implements AutoCloseable {

    public Resource toResource() {
        return new StorageResource(this);
    }

    @Override
    public void close() throws IOException {
        stream.close();
    }
}
