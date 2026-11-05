package com.im.pivot.service;

import com.im.pivot.storage.OssListing;
import com.im.pivot.storage.StoredObject;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * 控制台 OSS 文件管理：只操作配置中的 {@code storage.s3.bucket}（即 eim-uploads），
 * 不提供任何指定其它桶的入口。
 */
public interface OssAdminService {

    /** 按前缀列举一页目录内容；continuationToken 为空表示从第一页开始 */
    OssListing list(String prefix, String continuationToken);

    /** 上传文件到当前前缀下，同名对象会被覆盖 */
    OssListing.OssEntry upload(String prefix, MultipartFile file) throws IOException;

    /** 在当前前缀下新建文件夹 */
    OssListing.OssEntry createFolder(String prefix, String name) throws IOException;

    /** 删除文件；key 以 / 结尾时递归删除整个目录，返回删除的对象数量 */
    int delete(String key) throws IOException;

    /** 读取对象内容供下载 */
    StoredObject download(String key) throws IOException;
}
