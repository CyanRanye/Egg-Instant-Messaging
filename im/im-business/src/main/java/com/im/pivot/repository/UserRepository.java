package com.im.pivot.repository;

import com.im.pivot.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

/**
 * 用户仓库接口
 */
public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByUsername(String username);
    boolean existsByUsername(String username);
    Optional<User> findByPhone(String phone);
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
    List<User> findByUsernameIn(List<String> usernames);
    // 用户搜索（真分页）：模糊匹配账户号或昵称。
    // 昵称是唯一对用户可见的名字，只匹配账户号会让「搜昵称搜不到人」。
    // 不在这里排除已是好友的用户 —— 是否好友改由接口返回 isFriend 标记，前端据此禁用「添加」按钮。
    // COALESCE(NULLIF(...)) 兜住脏数据：昵称被写成空串时会退回匹配账户号，否则空串 LIKE 永远不命中。
    @Query(value = "SELECT u FROM User u WHERE LOWER(u.username) LIKE CONCAT('%', LOWER(:query), '%') " +
            "OR LOWER(COALESCE(NULLIF(u.nickname, ''), u.username)) LIKE CONCAT('%', LOWER(:query), '%')",
            countQuery = "SELECT COUNT(u) FROM User u WHERE LOWER(u.username) LIKE CONCAT('%', LOWER(:query), '%') " +
                    "OR LOWER(COALESCE(NULLIF(u.nickname, ''), u.username)) LIKE CONCAT('%', LOWER(:query), '%')")
    Page<User> searchUsersByKeyword(@Param("query") String query, Pageable pageable);

    @Query("SELECT u.age, COUNT(u) FROM User u WHERE u.age IS NOT NULL GROUP BY u.age")
    List<Object[]> getAgeDistribution();

    @Query("SELECT u.region, COUNT(u) FROM User u WHERE u.region IS NOT NULL GROUP BY u.region")
    List<Object[]> countUsersByRegion();

    @Query("SELECT u.gender, COUNT(u) FROM User u GROUP BY u.gender")
    List<Object[]> countUsersByGender();

    @Query("SELECT FUNCTION('DATE', u.joinDate), COUNT(u) FROM User u GROUP BY FUNCTION('DATE', u.joinDate) ORDER BY FUNCTION('DATE', u.joinDate)")
    List<Object[]> countUsersByJoinDate();

    /** 批量解除封禁（封禁到期定时任务使用）。 */
    @Modifying
    @Query("UPDATE User u SET u.isBanned = false WHERE u.id IN :userIds")
    int clearBanFlags(@Param("userIds") List<Long> userIds);
}