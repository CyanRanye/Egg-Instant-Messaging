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

    /**
     * email 在库里是非唯一索引（idx_email），存量数据允许多个账号共用同一邮箱。
     * 用 {@code existsByEmailAndUsernameNot} 判断「是否已被别的账号占用」，
     * 避免 {@code findByEmail} 在命中重复数据时抛 NonUniqueResultException。
     */
    boolean existsByEmailAndUsernameNot(String email, String username);
    List<User> findByUsernameIn(List<String> usernames);

    /**
     * 只取账户号的投影分页查询（随机推荐用）。
     *
     * <p>推荐接口只需要「全量用户名」来做 shuffle，用 {@code findAll} 会把密码哈希、
     * 简介等整行字段一起加载，用户量上万时每请求都是一次 O(N) 的对象分配。</p>
     */
    @Query(value = "SELECT u.username FROM User u",
            countQuery = "SELECT COUNT(u) FROM User u")
    Page<String> findAllUsernames(Pageable pageable);
    // 用户搜索（真分页）：模糊匹配账户号或昵称。
    // 昵称是唯一对用户可见的名字，只匹配账户号会让「搜昵称搜不到人」。
    // 不在这里排除已是好友的用户 —— 是否好友改由接口返回 isFriend 标记，前端据此禁用「添加」按钮。
    // COALESCE(NULLIF(...)) 兜住脏数据：昵称被写成空串时会退回匹配账户号，否则空串 LIKE 永远不命中。
    @Query(value = "SELECT u FROM User u WHERE LOWER(u.username) LIKE CONCAT('%', LOWER(:query), '%') " +
            "OR LOWER(COALESCE(NULLIF(u.nickname, ''), u.username)) LIKE CONCAT('%', LOWER(:query), '%')",
            countQuery = "SELECT COUNT(u) FROM User u WHERE LOWER(u.username) LIKE CONCAT('%', LOWER(:query), '%') " +
                    "OR LOWER(COALESCE(NULLIF(u.nickname, ''), u.username)) LIKE CONCAT('%', LOWER(:query), '%')")
    Page<User> searchUsersByKeyword(@Param("query") String query, Pageable pageable);

    /**
     * 用户搜索的「前缀」版本：`username LIKE :query%` 或 `nickname LIKE :query%`。
     *
     * <p>与 {@link #searchUsersByKeyword} 的区别是<b>不使用前导通配符</b>，因此可以走
     * `uk_username` 与 `idx_users_nickname` 索引，适合用户量大的主搜索入口；
     * 表字段使用 {@code utf8mb4_0900_ai_ci}（大小写不敏感），无需再包 {@code LOWER()}，
     * 否则函数会让索引失效。</p>
     *
     * <p>前缀没有命中时由调用方回退到 {@link #searchUsersByKeyword}（包含匹配），
     * 兼顾「搜昵称中间字」的老用法。</p>
     */
    @Query(value = "SELECT u FROM User u WHERE u.username LIKE CONCAT(:query, '%') " +
            "OR u.nickname LIKE CONCAT(:query, '%')",
            countQuery = "SELECT COUNT(u) FROM User u WHERE u.username LIKE CONCAT(:query, '%') " +
                    "OR u.nickname LIKE CONCAT(:query, '%')")
    Page<User> searchUsersByPrefix(@Param("query") String query, Pageable pageable);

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