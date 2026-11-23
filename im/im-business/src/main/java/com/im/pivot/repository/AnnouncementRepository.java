package com.im.pivot.repository;

import com.im.pivot.entity.Announcement;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 平台公告仓库
 */
public interface AnnouncementRepository extends JpaRepository<Announcement, Long> {

    /**
     * 按标签 + 关键字分页查询。空串/null 表示该条件不过滤。
     */
    @Query(value = "SELECT a FROM Announcement a WHERE "
            + "(:tag IS NULL OR :tag = '' OR a.tag = :tag) AND "
            + "(:keyword IS NULL OR :keyword = '' OR "
            + " LOWER(a.title) LIKE CONCAT('%', LOWER(:keyword), '%') OR "
            + " LOWER(a.tag) LIKE CONCAT('%', LOWER(:keyword), '%') OR "
            + " LOWER(a.content) LIKE CONCAT('%', LOWER(:keyword), '%'))",
            countQuery = "SELECT COUNT(a) FROM Announcement a WHERE "
                    + "(:tag IS NULL OR :tag = '' OR a.tag = :tag) AND "
                    + "(:keyword IS NULL OR :keyword = '' OR "
                    + " LOWER(a.title) LIKE CONCAT('%', LOWER(:keyword), '%') OR "
                    + " LOWER(a.tag) LIKE CONCAT('%', LOWER(:keyword), '%') OR "
                    + " LOWER(a.content) LIKE CONCAT('%', LOWER(:keyword), '%'))")
    Page<Announcement> search(@Param("tag") String tag,
                              @Param("keyword") String keyword,
                              Pageable pageable);
}
