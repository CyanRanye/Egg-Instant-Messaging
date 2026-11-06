package com.im.pivot.repository;

import com.im.pivot.entity.UserContact;
import jakarta.transaction.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/**
 * 用户联系人仓库接口
 */
public interface UserContactRepository extends JpaRepository<UserContact, Long> {

    List<UserContact> findByUsername(String username);

    boolean existsByUsernameAndContactUsername(String username, String contactUsername);

    @Query("SELECT u.contactUsername FROM UserContact u WHERE u.username = ?1")
    List<String> findContactUsernamesByUsername(String username);

    /**
     * 只查「本页候选人」是否是好友：搜索接口原先用
     * {@link #findContactUsernamesByUsername} 把全部好友拉进内存，
     * 好友越多内存与查询代价越大，而实际只需要给当前页几十条打标。
     */
    @Query("SELECT c.contactUsername FROM UserContact c "
            + "WHERE c.username = :username AND c.contactUsername IN :candidates")
    List<String> findFriendUsernamesIn(@Param("username") String username,
                                       @Param("candidates") Collection<String> candidates);

    /** 联系人列表分页版：配合联系人列表滚动触底加载 */
    @Query(value = "SELECT u.contactUsername FROM UserContact u WHERE u.username = ?1",
            countQuery = "SELECT COUNT(u) FROM UserContact u WHERE u.username = ?1")
    Page<String> findContactUsernamesByUsername(String username, Pageable pageable);

    /**
     * 联系人列表分页 + 关键字过滤（关键字为空时请改用上面的无参版本）。
     *
     * <p>关键字同时匹配账户号与昵称：展示给用户的是昵称，如果只按账户号搜，
     * 用户输入好友昵称就会搜不到人（账户号又不可改、且多数人不会去记）。</p>
     */
    @Query(value = "SELECT c.contactUsername FROM UserContact c WHERE c.username = ?1 " +
            "AND (LOWER(c.contactUsername) LIKE CONCAT('%', LOWER(?2), '%') " +
            "     OR c.contactUsername IN (SELECT u.username FROM User u " +
            "         WHERE LOWER(COALESCE(u.nickname, u.username)) LIKE CONCAT('%', LOWER(?2), '%')))",
            countQuery = "SELECT COUNT(c) FROM UserContact c WHERE c.username = ?1 " +
                    "AND (LOWER(c.contactUsername) LIKE CONCAT('%', LOWER(?2), '%') " +
                    "     OR c.contactUsername IN (SELECT u.username FROM User u " +
                    "         WHERE LOWER(COALESCE(u.nickname, u.username)) LIKE CONCAT('%', LOWER(?2), '%')))")
    Page<String> searchContactUsernamesByUsername(String username, String keyword, Pageable pageable);

    @Transactional
    @Modifying
    void deleteByUsernameAndContactUsername(String username, String contactUsername);
}