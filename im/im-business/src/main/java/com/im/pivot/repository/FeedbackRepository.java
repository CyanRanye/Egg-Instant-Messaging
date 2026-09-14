package com.im.pivot.repository;

import com.im.pivot.entity.Feedback;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

/**
 * 反馈仓库接口
 */
public interface FeedbackRepository extends JpaRepository<Feedback, Long> {
    List<Feedback> findByUsernameOrderByFeedbackTimeDesc(String username);
    List<Feedback> findAllByOrderByFeedbackTimeDesc();
    List<Feedback> findByIsAcceptedTrueOrderByFeedbackTimeDesc();

    @Modifying
    @Transactional
    @Query("UPDATE Feedback f SET f.content = :content WHERE f.id = :id AND f.username = :username AND f.isAccepted IS NULL")
    int updateFeedback(@Param("id") Long id, @Param("username") String username, @Param("content") String content);

    @Modifying
    @Transactional
    @Query("DELETE FROM Feedback f WHERE f.id = :id AND f.username = :username AND f.isAccepted IS NULL")
    int deleteFeedback(@Param("id") Long id, @Param("username") String username);

    @Modifying
    @Transactional
    @Query("UPDATE Feedback f SET f.isAccepted = :isAccepted, f.adminComment = :adminComment WHERE f.id = :id AND f.isAccepted IS NULL")
    int processFeedback(@Param("id") Long id, @Param("isAccepted") Boolean isAccepted, @Param("adminComment") String adminComment);
}