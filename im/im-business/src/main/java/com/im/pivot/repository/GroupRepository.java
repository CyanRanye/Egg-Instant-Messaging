package com.im.pivot.repository;

import com.im.pivot.entity.Group;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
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

    /**
     * 我加入的群聊：成员关系走 {@code ql_members} 的 (username) 索引子查询，
     * 不再用 {@code ql.members} 的前导通配符 LIKE，避免全表扫描。
     */
    @Query(value = "SELECT g FROM Group g WHERE g.id IN "
            + "(SELECT m.groupId FROM GroupMember m WHERE m.username = :username)",
            countQuery = "SELECT COUNT(g) FROM Group g WHERE g.id IN "
                    + "(SELECT m.groupId FROM GroupMember m WHERE m.username = :username)")
    Page<Group> findByMemberUsername(@Param("username") String username, Pageable pageable);

    /** 我加入的群聊：分页 + 群名关键字过滤（成员关系同样走 ql_members 索引） */
    @Query(value = "SELECT g FROM Group g WHERE g.id IN "
            + "(SELECT m.groupId FROM GroupMember m WHERE m.username = :username) "
            + "AND LOWER(g.name) LIKE CONCAT('%', LOWER(:keyword), '%')",
            countQuery = "SELECT COUNT(g) FROM Group g WHERE g.id IN "
                    + "(SELECT m.groupId FROM GroupMember m WHERE m.username = :username) "
                    + "AND LOWER(g.name) LIKE CONCAT('%', LOWER(:keyword), '%')")
    Page<Group> findByMemberUsernameAndNameKeyword(@Param("username") String username,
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

    /**
     * 写路径专用：悲观写锁读取群行，串行化「入群 / 踢人 / 退群」对 members CSV 与 total_members 的读改写，
     * 避免并发接受两个申请时互相覆盖成员变更。
     * <p>必须在 {@code @Transactional} 事务内调用，锁随事务结束释放；读路径仍用 {@link #findById}。</p>
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM Group g WHERE g.id = :id")
    Optional<Group> findByIdForUpdate(@Param("id") Long id);

    @Query(value = "SELECT g FROM Group g WHERE g.name LIKE %:query%",
            countQuery = "SELECT COUNT(g) FROM Group g WHERE g.name LIKE %:query%")
    Page<Group> searchGroups(@Param("query") String query, Pageable pageable);

    @Transactional
    @Modifying
    @Query("UPDATE Group g SET g.totalMembers = g.totalMembers - 1, g.members = :members WHERE g.id = :groupId")
    void updateGroupMembers(
            @Param("groupId") Long groupId,
            @Param("members") String members);

    /** 管理端：全平台群聊分页（群名或群主模糊匹配），无关键字时查全部 */
    @Query(value = "SELECT g FROM Group g WHERE :keyword IS NULL OR :keyword = '' "
            + "OR LOWER(g.name) LIKE CONCAT('%', LOWER(:keyword), '%') "
            + "OR LOWER(g.owner) LIKE CONCAT('%', LOWER(:keyword), '%')",
            countQuery = "SELECT COUNT(g) FROM Group g WHERE :keyword IS NULL OR :keyword = '' "
                    + "OR LOWER(g.name) LIKE CONCAT('%', LOWER(:keyword), '%') "
                    + "OR LOWER(g.owner) LIKE CONCAT('%', LOWER(:keyword), '%')")
    Page<Group> findAllForAdmin(@Param("keyword") String keyword, Pageable pageable);
}