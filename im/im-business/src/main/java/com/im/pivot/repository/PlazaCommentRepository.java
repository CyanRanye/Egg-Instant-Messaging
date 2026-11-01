package com.im.pivot.repository;

import com.im.pivot.entity.PlazaComment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 广场帖子留言仓库（按帖子 ID 索引）
 */
public interface PlazaCommentRepository extends JpaRepository<PlazaComment, Long> {

    /** 某帖留言分页（按时间正序，先发的在前，翻页语义稳定） */
    Page<PlazaComment> findByPostId(Long postId, Pageable pageable);

    /** 删帖时级联清空该帖全部留言 */
    @Modifying
    @Query("DELETE FROM PlazaComment c WHERE c.postId = :postId")
    int deleteByPostId(@Param("postId") Long postId);
}
