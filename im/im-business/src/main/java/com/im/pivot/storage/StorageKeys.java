package com.im.pivot.storage;

import java.net.URLConnection;

/**
 * 对象 key 工具：保持现有的相对路径语义，并处理存量数据里的绝对路径。
 */
public final class StorageKeys {

    private StorageKeys() {
    }

    /**
     * 去掉客户端文件名中的路径部分，避免生成子目录或越权路径。
     */
    public static String safeName(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            return "file";
        }
        String name = originalFilename.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\r\\n\\t]", "_").trim();
        return name.isEmpty() ? "file" : name;
    }

    /**
     * 把存量数据中的绝对/相对路径转换为对象 key。
     * 例如：/app/uploads/wj/a.zip、C:/app/uploads/wj/a.zip、uploads/wj/a.zip → wj/a.zip
     */
    public static String toKey(String storedPath) {
        if (storedPath == null || storedPath.isBlank()) {
            return "";
        }
        String path = storedPath.replace('\\', '/').trim();
        int idx = path.indexOf("uploads/");
        if (idx >= 0) {
            path = path.substring(idx + "uploads/".length());
        }
        while (path.startsWith("/")) {
            path = path.substring(1);
        }
        return path;
    }

    public static String basename(String key) {
        if (key == null) {
            return "";
        }
        int slash = key.lastIndexOf('/');
        return slash >= 0 ? key.substring(slash + 1) : key;
    }

    /**
     * 校验 key：禁止空 key、绝对路径和 ../ 路径段。
     */
    public static boolean isValidKey(String key) {
        if (key == null || key.isBlank() || key.startsWith("/") || key.indexOf('\0') >= 0) {
            return false;
        }
        for (String part : key.split("/")) {
            if (".".equals(part) || "..".equals(part)) {
                return false;
            }
        }
        return true;
    }

    public static String contentType(String key) {
        String guessed = URLConnection.guessContentTypeFromName(key);
        return guessed != null ? guessed : "application/octet-stream";
    }
}
