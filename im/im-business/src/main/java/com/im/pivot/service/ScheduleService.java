package com.im.pivot.service;

import com.im.pivot.entity.Schedule;
import com.im.pivot.repository.ScheduleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * 会议服务
 */
@Service
@RequiredArgsConstructor
public class ScheduleService {
    private final ScheduleRepository scheduleRepository;

    public List<Schedule> getAllSchedules(String userId) {
        return scheduleRepository.findByUserIdOrderByScheduleTimeAsc(userId);
    }

    public List<Schedule> getTodaySchedules(String userId) {
        return getSchedulesInRange(userId, LocalDate.now(), LocalDate.now().plusDays(1));
    }

    public List<Schedule> getTomorrowSchedules(String userId) {
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        return getSchedulesInRange(userId, tomorrow, tomorrow.plusDays(1));
    }

    public List<Schedule> getSchedulesByDate(String userId, LocalDate date) {
        return getSchedulesInRange(userId, date, date.plusDays(1));
    }

    private List<Schedule> getSchedulesInRange(String userId, LocalDate from, LocalDate toExclusive) {
        return scheduleRepository.findByUserIdAndTimeRange(
                userId, from.atStartOfDay(), toExclusive.atStartOfDay());
    }

    public List<Schedule> getUpcomingSchedules(String userId, int days) {
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusDays(days).with(LocalTime.MAX);
        return scheduleRepository.findByUserIdAndTimeRange(userId, start, end);
    }

    public Schedule saveSchedule(Schedule schedule) {
        return scheduleRepository.save(schedule);
    }

    public void deleteSchedule(Long id) {
        scheduleRepository.deleteById(id);
    }

    public Schedule getScheduleById(Long id) {
        return scheduleRepository.findById(id).orElse(null);
    }
}