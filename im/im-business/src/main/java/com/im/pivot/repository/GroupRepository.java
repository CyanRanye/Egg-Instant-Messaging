package com.im.pivot.repository;

import com.im.pivot.entity.Group;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Optional;

/**
 * 群仓库接口
 */
public interface GroupRepository extends JpaRepository<Group, Long> {

    @Query("SELECT g FROM Group g WHERE g.members = :username OR " +
            "g.members LIKE CONCAT(:username, ',%') OR " +
            "g.members LIKE CONCAT('%,', :username) OR " +
            "g.members LIKE CONCAT('%,', :username, ',%')")
    List<Group> findByMembersContaining(@Param("username") String username);

    List<Group> findByOwner(@Param("owner") String owner);

    Optional<Group> findByName(@Param("name") String name);

    @Query(value = "SELECT g FROM Group g WHERE g.name LIKE %:query%",
            countQuery = "SELECT COUNT(g) FROM Group g WHERE g.name LIKE %:query%")
    Page<Group> searchGroups(@Param("query") String query, Pageable pageable);

    @Transactional
    @Modifying
    @Query("UPDATE Group g SET g.totalMembers = g.totalMembers - 1, g.members = :members WHERE g.id = :groupId")
    void updateGroupMembers(
            @Param("groupId") Long groupId,
            @Param("members") String members);
}