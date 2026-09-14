package com.im.pivot.repository;

import com.im.pivot.entity.Schedule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 计划任务仓库接口
 */
@Repository
public interface ScheduleRepository extends JpaRepository<Schedule, Long> {

    List<Schedule> findByUserIdOrderByScheduleTimeAsc(String userId);

    @Query("SELECT s FROM Schedule s WHERE s.userId = :userId AND s.scheduleTime >= :start AND s.scheduleTime < :end ORDER BY s.scheduleTime ASC")
    List<Schedule> findByUserIdAndTimeRange(String userId, LocalDateTime start, LocalDateTime end);
}