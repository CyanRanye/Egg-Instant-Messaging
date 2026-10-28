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

    // 成员匹配的谓词多处复用，抽成常量避免分页版和关键字版各写一份导致漏改
    String MEMBER_MATCH = "g.members = :username OR " +
            "g.members LIKE CONCAT(:username, ',%') OR " +
            "g.members LIKE CONCAT('%,', :username) OR " +
            "g.members LIKE CONCAT('%,', :username, ',%')";

    @Query("SELECT g FROM Group g WHERE " + MEMBER_MATCH)
    List<Group> findByMembersContaining(@Param("username") String username);

    /** 我加入的群聊：分页版 */
    @Query(value = "SELECT g FROM Group g WHERE " + MEMBER_MATCH,
            countQuery = "SELECT COUNT(g) FROM Group g WHERE " + MEMBER_MATCH)
    Page<Group> findByMembersContaining(@Param("username") String username, Pageable pageable);

    /** 我加入的群聊：分页 + 群名关键字过滤 */
    @Query(value = "SELECT g FROM Group g WHERE (" + MEMBER_MATCH + ") " +
            "AND LOWER(g.name) LIKE CONCAT('%', LOWER(:keyword), '%')",
            countQuery = "SELECT COUNT(g) FROM Group g WHERE (" + MEMBER_MATCH + ") " +
                    "AND LOWER(g.name) LIKE CONCAT('%', LOWER(:keyword), '%')")
    Page<Group> findByMembersContainingAndNameKeyword(@Param("username") String username,
                                                      @Param("keyword") String keyword,
                                                      Pageable pageable);

    List<Group> findByOwner(@Param("owner") String owner);

    /** 我管理的群聊：分页版 */
    Page<Group> findByOwner(@Param("owner") String owner, Pageable pageable);

    /** 我管理的群聊：分页 + 群名关键字过滤 */
    @Query(value = "SELECT g FROM Group g WHERE g.owner = :owner " +
            "AND LOWER(g.name) LIKE CONCAT('%', LOWER(:keyword), '%')",
            countQuery = "SELECT COUNT(g) FROM Group g WHERE g.owner = :owner " +
                    "AND LOWER(g.name) LIKE CONCAT('%', LOWER(:keyword), '%')")
    Page<Group> findByOwnerAndNameKeyword(@Param("owner") String owner,
                                          @Param("keyword") String keyword,
                                          Pageable pageable);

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