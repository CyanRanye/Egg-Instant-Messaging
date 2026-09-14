package com.im.pivot.repository;

import com.im.pivot.entity.MomentsPost;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

/**
 * 朋友圈帖子仓库接口
 */
public interface MomentsPostRepository extends JpaRepository<MomentsPost, Long> {
    List<MomentsPost> findByUsernameIn(List<String> usernames);

    @Query("SELECT p FROM MomentsPost p WHERE p.username IN :usernames ORDER BY p.createdAt DESC")
    List<MomentsPost> findPostsByUsernamesOrderByCreatedAtDesc(@Param("usernames") List<String> usernames);

    List<MomentsPost> findByUsernameOrderByCreatedAtDesc(String username);
}