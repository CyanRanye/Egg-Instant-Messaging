package com.im.pivot.storage;

/**
 * 对象不存在（用于把 404 转成业务层可识别的异常）。
 */
public class StorageObjectNotFoundException extends RuntimeException {

    public StorageObjectNotFoundException(String key) {
        super("对象不存在: " + key);
    }

    public StorageObjectNotFoundException(String key, Throwable cause) {
        super("对象不存在: " + key, cause);
    }
}
