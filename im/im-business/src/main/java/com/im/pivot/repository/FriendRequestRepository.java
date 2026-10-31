package com.im.pivot.repository;

import com.im.pivot.entity.FriendRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 好友请求仓库接口
 */
public interface FriendRequestRepository extends JpaRepository<FriendRequest, Long> {
    Optional<FriendRequest> findByFromUserAndToUser(String fromUser, String toUser);
    List<FriendRequest> findByToUserAndStatus(String toUser, FriendRequest.Status status);

    /**
     * 批量查询「我发出去、仍待对方处理」的请求。
     *
     * <p>用户搜索页一次最多返回 {@code MAX_PAGE_SIZE} 条，逐条查库会变成 N+1，
     * 因此按 toUser IN (...) 一次取回，再在内存里转成 Set 做标记。</p>
     */
    List<FriendRequest> findByFromUserAndToUserInAndStatus(String fromUser,
                                                           Collection<String> toUsers,
                                                           FriendRequest.Status status);

    /**
     * 批量查询「对方发给我、仍待我处理」的请求（搜索页据此展示「待你确认」）。
     */
    List<FriendRequest> findByToUserAndFromUserInAndStatus(String toUser,
                                                           Collection<String> fromUsers,
                                                           FriendRequest.Status status);
}