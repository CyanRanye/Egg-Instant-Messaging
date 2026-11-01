package com.im.pivot.repository;

import com.im.pivot.entity.PlazaPost;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;

/**
 * 广场帖子仓库
 *
 * <p>关键字为空时传 "%%" 即可命中全部（LIKE '%%' 恒真），
 * 避免为「有/无关键字」各写一套方法。</p>
 */
public interface PlazaPostRepository extends JpaRepository<PlazaPost, Long> {

    /**
     * 广场大厅：所有人可见的公开帖（不看好友关系）。
     */
    @Query("SELECT p FROM PlazaPost p WHERE p.visibility = 1 AND (" +
            "LOWER(COALESCE(p.content, '')) LIKE :kw " +
            "OR LOWER(COALESCE(p.nickname, p.username)) LIKE :kw)")
    Page<PlazaPost> searchPublicPosts(@Param("kw") String kw, Pageable pageable);

    /**
     * 指定作者的帖子：好友维度传 (1,2) 两种可见范围，我的维度传 (1,2,3)。
     */
    @Query("SELECT p FROM PlazaPost p WHERE p.username = :username " +
            "AND p.visibility IN :visibilities AND (" +
            "LOWER(COALESCE(p.content, '')) LIKE :kw " +
            "OR LOWER(COALESCE(p.nickname, p.username)) LIKE :kw)")
    Page<PlazaPost> searchPostsByAuthor(@Param("username") String username,
                                        @Param("visibilities") Collection<Integer> visibilities,
                                        @Param("kw") String kw,
                                        Pageable pageable);

    /**
     * 好友聚合时间线：当前用户全部好友的 1-公开 + 2-仅限好友 帖子，按发布时间倒序。
     *
     * <p>用子查询取好友集合而不是把几百个账户号塞进 IN 参数，
     * 避免好友多了以后拼接超长 SQL、以及分页 count 语句膨胀。</p>
     */
    @Query(value = "SELECT p FROM PlazaPost p WHERE p.visibility IN :visibilities " +
            "AND p.username IN (SELECT c.contactUsername FROM UserContact c WHERE c.username = :viewer) " +
            "AND (LOWER(COALESCE(p.content, '')) LIKE :kw " +
            "OR LOWER(COALESCE(p.nickname, p.username)) LIKE :kw)",
            countQuery = "SELECT COUNT(p) FROM PlazaPost p WHERE p.visibility IN :visibilities " +
                    "AND p.username IN (SELECT c.contactUsername FROM UserContact c WHERE c.username = :viewer) " +
                    "AND (LOWER(COALESCE(p.content, '')) LIKE :kw " +
                    "OR LOWER(COALESCE(p.nickname, p.username)) LIKE :kw)")
    Page<PlazaPost> searchFriendFeed(@Param("viewer") String viewer,
                                     @Param("visibilities") Collection<Integer> visibilities,
                                     @Param("kw") String kw,
                                     Pageable pageable);

    /** 留言数 +1，避免整行覆盖写（并发下不丢计数） */
    @Modifying
    @Query("UPDATE PlazaPost p SET p.commentCount = p.commentCount + 1 WHERE p.id = :id")
    int increaseCommentCount(@Param("id") Long id);
}
