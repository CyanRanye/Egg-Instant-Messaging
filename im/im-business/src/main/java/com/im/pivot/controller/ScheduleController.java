package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.pivot.service.ScheduleService;
import com.im.pivot.entity.Schedule;
import com.im.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;

/**
 * 会议日程控制器
 */
@RestController
@RequestMapping("/api/schedules")
@RequiredArgsConstructor
public class ScheduleController {
    private final ScheduleService scheduleService;

    @EncryptedApi
    @GetMapping
    public R<List<Schedule>> getAllSchedules(@RequestHeader("X-User-Id") String userId) {
        return R.ok(scheduleService.getAllSchedules(userId));
    }

    @EncryptedApi
    @GetMapping("/today")
    public R<List<Schedule>> getTodaySchedules(@RequestHeader("X-User-Id") String userId) {
        return R.ok(scheduleService.getTodaySchedules(userId));
    }

    @EncryptedApi
    @GetMapping("/tomorrow")
    public R<List<Schedule>> getTomorrowSchedules(@RequestHeader("X-User-Id") String userId) {
        return R.ok(scheduleService.getTomorrowSchedules(userId));
    }

    @EncryptedApi
    @GetMapping("/date/{date}")
    public R<List<Schedule>> getSchedulesByDate(
            @RequestHeader("X-User-Id") String userId,
            @PathVariable String date) {
        LocalDate localDate = LocalDate.parse(date);
        return R.ok(scheduleService.getSchedulesByDate(userId, localDate));
    }

    @EncryptedApi
    @GetMapping("/upcoming/{days}")
    public R<List<Schedule>> getUpcomingSchedules(
            @RequestHeader("X-User-Id") String userId,
            @PathVariable int days) {
        return R.ok(scheduleService.getUpcomingSchedules(userId, days));
    }

    @EncryptedApi
    @PostMapping
    public R<Schedule> createSchedule(
            @RequestHeader("X-User-Id") String userId,
            @RequestBody Schedule schedule) {
        schedule.setUserId(userId);
        return R.ok(scheduleService.saveSchedule(schedule));
    }

    @EncryptedApi
    @PostMapping("/{id}")
    public R<Schedule> updateSchedule(
            @RequestHeader("X-User-Id") String userId,
            @PathVariable Long id,
            @RequestBody Schedule schedule) {
        Schedule existing = scheduleService.getScheduleById(id);
        if (existing == null || !existing.getUserId().equals(userId)) {
            return R.notFound("日程不存在");
        }
        schedule.setId(id);
        schedule.setUserId(userId);
        return R.ok(scheduleService.saveSchedule(schedule));
    }

    @EncryptedApi
    @PostMapping("/delete/{id}")
    public R<Void> deleteSchedule(
            @RequestHeader("X-User-Id") String userId,
            @PathVariable Long id) {
        Schedule existing = scheduleService.getScheduleById(id);
        if (existing == null || !existing.getUserId().equals(userId)) {
            return R.notFound("日程不存在");
        }
        scheduleService.deleteSchedule(id);
        return R.ok();
    }
}