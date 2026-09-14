package com.im.pivot.repository;

import com.im.pivot.entity.FileTransfer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;

/**
 * 文件传输仓库接口
 */
@Repository
public interface FileTransferRepository extends JpaRepository<FileTransfer, Long> {
    List<FileTransfer> findBySenderUsername(String senderUsername);
    List<FileTransfer> findByReceiverUsername(String receiverUsername);
    List<FileTransfer> findBySenderUsernameOrReceiverUsername(String senderUsername, String receiverUsername);
    List<FileTransfer> findBySenderUsernameAndReceiverUsername(String senderUsername, String receiverUsername);
}
