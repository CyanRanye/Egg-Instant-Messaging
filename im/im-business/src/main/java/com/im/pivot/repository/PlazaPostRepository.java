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
 * <p>「无关键字 / 有关键字」各有一套查询：无关键字时不再传 {@code LIKE '%%'}，
 * 直接按可见范围 + 索引排序分页，避免每页都做一次全表 LIKE 扫描与 count 全表扫描。
 * 关键字查询仍保留 LIKE（全文索引不在本轮范围，残余成本见各方法注释）。</p>
 */
public interface PlazaPostRepository extends JpaRepository<PlazaPost, Long> {

    // ==================== 管理端广场管理 ====================

    /**
     * 管理端：全可见性分页。{@code visibility} 为 null 时查全部（含仅好友/私密），
     * 否则按指定可见性过滤；{@code keyword} 为 null 或空时不过滤正文/作者。
     */
    @Query(value = "SELECT p FROM PlazaPost p WHERE "
            + "(:visibility IS NULL OR p.visibility = :visibility) AND "
            + "(:keyword IS NULL OR :keyword = '' OR "
            + " LOWER(p.content) LIKE CONCAT('%', LOWER(:keyword), '%') OR "
            + " LOWER(p.username) LIKE CONCAT('%', LOWER(:keyword), '%') OR "
            + " LOWER(p.nickname) LIKE CONCAT('%', LOWER(:keyword), '%'))",
            countQuery = "SELECT COUNT(p) FROM PlazaPost p WHERE "
                    + "(:visibility IS NULL OR p.visibility = :visibility) AND "
                    + "(:keyword IS NULL OR :keyword = '' OR "
                    + " LOWER(p.content) LIKE CONCAT('%', LOWER(:keyword), '%') OR "
                    + " LOWER(p.username) LIKE CONCAT('%', LOWER(:keyword), '%') OR "
                    + " LOWER(p.nickname) LIKE CONCAT('%', LOWER(:keyword), '%'))")
    Page<PlazaPost> findAllForAdmin(@Param("visibility") Integer visibility,
                                    @Param("keyword") String keyword,
                                    Pageable pageable);

    /**
     * 广场大厅（无关键字）：所有人可见的公开帖（不看好友关系）。
     */
    @Query(value = "SELECT p FROM PlazaPost p WHERE p.visibility = 1",
            countQuery = "SELECT COUNT(p) FROM PlazaPost p WHERE p.visibility = 1")
    Page<PlazaPost> findPublicPostsWithoutKeyword(Pageable pageable);

    /**
     * 广场大厅（有关键字）。
     *
     * <p>残余成本：{@code LOWER(content) LIKE '%kw%'} 无法走索引，关键字搜索仍会全表扫描。</p>
     */
    @Query("SELECT p FROM PlazaPost p WHERE p.visibility = 1 AND (" +
            "LOWER(COALESCE(p.content, '')) LIKE :kw " +
            "OR LOWER(COALESCE(p.nickname, p.username)) LIKE :kw)")
    Page<PlazaPost> searchPublicPosts(@Param("kw") String kw, Pageable pageable);

    /**
     * 指定作者的帖子（无关键字）：好友维度传 (1,2) 两种可见范围，我的维度传 (1,2,3)。
     */
    @Query(value = "SELECT p FROM PlazaPost p WHERE p.username = :username " +
            "AND p.visibility IN :visibilities",
            countQuery = "SELECT COUNT(p) FROM PlazaPost p WHERE p.username = :username " +
                    "AND p.visibility IN :visibilities")
    Page<PlazaPost> findPostsByAuthorWithoutKeyword(@Param("username") String username,
                                                    @Param("visibilities") Collection<Integer> visibilities,
                                                    Pageable pageable);

    /**
     * 指定作者的帖子（有关键字）。
     *
     * <p>残余成本：关键字 LIKE 仍无法走索引。</p>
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
     * 好友聚合时间线（无关键字）：当前用户全部好友的 1-公开 + 2-仅限好友 帖子，按发布时间倒序。
     *
     * <p>用子查询取好友集合而不是把几百个账户号塞进 IN 参数，
     * 避免好友多了以后拼接超长 SQL、以及分页 count 语句膨胀。</p>
     */
    @Query(value = "SELECT p FROM PlazaPost p WHERE p.visibility IN :visibilities " +
            "AND p.username IN (SELECT c.contactUsername FROM UserContact c WHERE c.username = :viewer)",
            countQuery = "SELECT COUNT(p) FROM PlazaPost p WHERE p.visibility IN :visibilities " +
                    "AND p.username IN (SELECT c.contactUsername FROM UserContact c WHERE c.username = :viewer)")
    Page<PlazaPost> findFriendFeedWithoutKeyword(@Param("viewer") String viewer,
                                                 @Param("visibilities") Collection<Integer> visibilities,
                                                 Pageable pageable);

    /**
     * 好友聚合时间线（有关键字）。
     *
     * <p>残余成本：关键字 LIKE 仍无法走索引。</p>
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
