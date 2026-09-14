package com.im.pivot.repository;

import com.im.pivot.entity.Memo;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 语音备忘录仓库接口
 */
public interface MemoRepository extends JpaRepository<Memo, Long> {
    List<Memo> findByUsernameOrderByCreatedTimeDesc(String username);
    Optional<Memo> findByAudioPathAndUsername(String audioPath, String username);
    Optional<Memo> findByIdAndUsername(Long id, String username);

    @Query("SELECT m FROM Memo m WHERE m.username = :username AND m.createdTime >= :start AND m.createdTime < :end ORDER BY m.createdTime DESC")
    List<Memo> findTodayMemosByUser(@Param("username") String username,
                                    @Param("start") LocalDateTime start,
                                    @Param("end") LocalDateTime end);

    @Modifying
    @Transactional
    @Query("UPDATE Memo m SET m.content = :content, m.audioPath = :audioPath WHERE m.id = :id AND m.username = :username")
    int updateMemo(@Param("id") Long id, @Param("username") String username,
                   @Param("content") String content, @Param("audioPath") String audioPath);

    @Modifying
    @Transactional
    @Query("DELETE FROM Memo m WHERE m.id = :id AND m.username = :username")
    int deleteMemo(@Param("id") Long id, @Param("username") String username);
}