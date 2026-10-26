package com.im.pivot.storage;

import org.springframework.core.io.AbstractResource;

import java.io.IOException;
import java.io.InputStream;

/**
 * 把对象存储对象包装成 Spring Resource，便于沿用原有的 ResponseEntity&lt;Resource&gt; 写法。
 */
public class StorageResource extends AbstractResource {

    private final StoredObject object;

    public StorageResource(StoredObject object) {
        this.object = object;
    }

    @Override
    public String getDescription() {
        return "object storage resource [" + object.key() + "]";
    }

    @Override
    public InputStream getInputStream() throws IOException {
        return object.stream();
    }

    @Override
    public boolean exists() {
        return true;
    }

    @Override
    public long contentLength() {
        return object.size();
    }

    @Override
    public String getFilename() {
        return StorageKeys.basename(object.key());
    }
}
