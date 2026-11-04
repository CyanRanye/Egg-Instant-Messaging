package com.im.pivot.service;

import com.im.pivot.entity.FileTransfer;
import com.im.pivot.storage.StoredObject;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;

/**
 * 文件传输服务
 */
public interface FileTransferService {
    /**
     * 下载所需的对象与文件名（鉴权通过后返回，由 Controller 输出响应）
     */
    record DownloadPayload(StoredObject object, String filename) {
    }

    /**
     * 保存 ZIP 文件传输记录
     */
    FileTransfer saveFileTransfer(MultipartFile file, String senderUsername, String receiverUsername);

    /**
     * 查询用户收发的全部文件
     */
    List<FileTransfer> getFilesForUser(String username);

    /**
     * 查询两个用户之间的单向文件记录
     */
    List<FileTransfer> getFilesBetweenUsers(String user1, String user2);

    /**
     * 上传文件（ZIP），返回落库后的记录
     */
    FileTransfer uploadFile(MultipartFile file, String receiver, String sender);

    /**
     * 获取用户自己的文件列表
     */
    List<FileTransfer> getMyFiles(String username);

    /**
     * 获取与某位联系人互相传输的文件（双向合并）
     */
    List<FileTransfer> getSharedFiles(String username, String contact);

    /**
     * 删除文件
     */
    void deleteFileForUser(Long fileId, String username);

    /**
     * 准备下载：校验归属并读取对象存储
     */
    DownloadPayload prepareDownload(Long fileId, String username);

    /**
     * 删除文件记录与对象存储对象（仅发送者）
     */
    void deleteFile(Long fileId, String username);
}
