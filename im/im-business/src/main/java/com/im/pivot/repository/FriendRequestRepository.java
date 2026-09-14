package com.im.pivot.repository;

import com.im.pivot.entity.FriendRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

/**
 * 好友请求仓库接口
 */
public interface FriendRequestRepository extends JpaRepository<FriendRequest, Long> {
    Optional<FriendRequest> findByFromUserAndToUser(String fromUser, String toUser);
    List<FriendRequest> findByToUserAndStatus(String toUser, FriendRequest.Status status);
}