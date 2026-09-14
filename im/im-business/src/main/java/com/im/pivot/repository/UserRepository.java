package com.im.pivot.repository;

import com.im.pivot.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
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
    // 用户搜索（真分页）：模糊匹配用户名，并在 SQL 层排除已是联系人的用户
    @Query(value = "SELECT u FROM User u WHERE LOWER(u.username) LIKE CONCAT('%', LOWER(:query), '%') " +
            "AND (:excludeEmpty = true OR u.username NOT IN :excludeUsernames)",
            countQuery = "SELECT COUNT(u) FROM User u WHERE LOWER(u.username) LIKE CONCAT('%', LOWER(:query), '%') " +
                    "AND (:excludeEmpty = true OR u.username NOT IN :excludeUsernames)")
    Page<User> searchUsersExcluding(@Param("query") String query,
                                    @Param("excludeUsernames") Collection<String> excludeUsernames,
                                    @Param("excludeEmpty") boolean excludeEmpty,
                                    Pageable pageable);
    long countByIsSuperAdmin(Boolean isSuperAdmin);

    @Query("SELECT u.age, COUNT(u) FROM User u WHERE u.age IS NOT NULL GROUP BY u.age")
    List<Object[]> getAgeDistribution();

    @Query("SELECT u.region, COUNT(u) FROM User u WHERE u.region IS NOT NULL GROUP BY u.region")
    List<Object[]> countUsersByRegion();

    @Query("SELECT u.gender, COUNT(u) FROM User u GROUP BY u.gender")
    List<Object[]> countUsersByGender();

    @Query("SELECT FUNCTION('DATE', u.joinDate), COUNT(u) FROM User u GROUP BY FUNCTION('DATE', u.joinDate) ORDER BY FUNCTION('DATE', u.joinDate)")
    List<Object[]> countUsersByJoinDate();
}