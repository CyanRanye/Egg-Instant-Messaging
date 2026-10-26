package com.im.pivot.storage;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;

/**
 * 对象存储抽象。key 使用与 /uploads 相同的相对路径（如 avatar.png、pyq/xxx.jpg），
 * 便于在 local 与 S3 兼容存储之间切换而不改数据库和前端 URL。
 */
public interface ObjectStorageService {

    void put(String key, MultipartFile file) throws IOException;

    void put(String key, InputStream stream, long size, String contentType) throws IOException;

    StoredObject get(String key) throws IOException;

    boolean exists(String key);

    void delete(String key) throws IOException;
}
