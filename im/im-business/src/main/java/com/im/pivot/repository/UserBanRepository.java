package com.im.pivot.repository;

import com.im.pivot.entity.UserBan;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 用户封禁记录仓库。
 */
public interface UserBanRepository extends JpaRepository<UserBan, Long> {

    Optional<UserBan> findByUserId(Long userId);

    /** 全部封禁记录分页，按创建时间倒序。 */
    Page<UserBan> findAllByOrderByCreatedAtDesc(Pageable pageable);

    /** 指定用户的封禁记录分页。 */
    Page<UserBan> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    /** 已到期的封禁记录（到期时间不晚于当前时间）。 */
    List<UserBan> findByBanExpireTimeLessThanEqual(LocalDateTime now);

    /** 批量删除已到期的封禁记录。 */
    @Modifying
    @Transactional
    @Query("DELETE FROM UserBan b WHERE b.banExpireTime <= :now")
    int deleteExpired(@Param("now") LocalDateTime now);
}
