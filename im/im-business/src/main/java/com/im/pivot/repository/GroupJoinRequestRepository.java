package com.im.pivot.repository;

import com.im.pivot.entity.GroupJoinRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Optional;

/**
 * 群加入请求仓库接口
 */
public interface GroupJoinRequestRepository extends JpaRepository<GroupJoinRequest, Long> {

    @Query("SELECT r FROM GroupJoinRequest r WHERE r.applicant = :applicant ORDER BY r.createdAt DESC")
    List<GroupJoinRequest> findByApplicant(@Param("applicant") String applicant);

    @Query("SELECT r FROM GroupJoinRequest r WHERE r.groupOwner = :groupOwner ORDER BY r.createdAt DESC")
    List<GroupJoinRequest> findByGroupOwner(@Param("groupOwner") String groupOwner);

    @Query("SELECT r FROM GroupJoinRequest r WHERE r.groupId = :groupId AND r.status = :status ORDER BY r.createdAt DESC")
    List<GroupJoinRequest> findByGroupIdAndStatus(
            @Param("groupId") Long groupId,
            @Param("status") GroupJoinRequest.Status status);

    @Query("SELECT r FROM GroupJoinRequest r WHERE r.groupId = :groupId AND r.applicant = :applicant")
    Optional<GroupJoinRequest> findByGroupIdAndApplicant(
            @Param("groupId") Long groupId,
            @Param("applicant") String applicant);

    /** 管理端解散群聊：清理该群的全部入群申请记录 */
    @Transactional
    @Modifying
    @Query("DELETE FROM GroupJoinRequest r WHERE r.groupId = :groupId")
    int deleteByGroupId(@Param("groupId") Long groupId);
}