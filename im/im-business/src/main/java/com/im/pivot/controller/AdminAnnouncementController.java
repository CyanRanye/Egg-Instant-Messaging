package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.pivot.entity.UpdateAnnouncement;
import com.im.pivot.repository.UpdateAnnouncementRepository;
import com.im.pivot.service.AdminUserService;
import com.im.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 管理端更新公告控制器
 * 新增 / 编辑 / 删除 / 分页查看，需超级管理员权限
 */
@RestController
@RequestMapping("/api/pw/announcements")
@RequiredArgsConstructor
public class AdminAnnouncementController {
    private final UpdateAnnouncementRepository announcementRepository;
    private final AdminUserService adminUserService;

    private boolean isAdmin(String username) {
        return username != null && adminUserService.isSuperAdmin(username);
    }

    /** 管理端：分页查看公告 */
    @EncryptedApi
    @GetMapping("/page")
    public R<?> page(
            @RequestHeader("X-Username") String username,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        if (!isAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        Page<UpdateAnnouncement> result = announcementRepository.findAll(
                PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50),
                        Sort.by(Sort.Direction.DESC, "id")));
        return R.ok(buildPageMap(result, page, size));
    }

    // 组装分页响应结构（内容 / 总数 / 总页数 / 当前页 / 每页条数）
    static Map<String, Object> buildPageMap(Page<?> result, int page, int size) {
        Map<String, Object> map = new HashMap<>();
        map.put("content", result.getContent());
        map.put("totalElements", result.getTotalElements());
        map.put("totalPages", result.getTotalPages());
        map.put("page", page);
        map.put("size", size);
        return map;
    }

    /** 管理端：新增公告 */
    @EncryptedApi
    @PostMapping
    public R<Map<String, Object>> create(
            @RequestHeader("X-Username") String username,
            @RequestBody UpdateAnnouncement announcement) {
        Map<String, Object> response = new HashMap<>();
        if (!isAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        if (announcement.getTitle() == null || announcement.getTitle().isBlank()) {
            return R.badRequest("标题不能为空");
        }
        announcement.setId(null);
        announcement.setCreatedAt(LocalDateTime.now());
        announcement.setUpdatedAt(LocalDateTime.now());
        UpdateAnnouncement saved = announcementRepository.save(announcement);
        response.put("message", "公告创建成功");
        response.put("announcement", saved);
        return R.ok(response);
    }

    /** 管理端：编辑公告 */
    @EncryptedApi
    @PostMapping("/{id}")
    public R<Map<String, Object>> update(
            @RequestHeader("X-Username") String username,
            @PathVariable Long id,
            @RequestBody UpdateAnnouncement announcement) {
        Map<String, Object> response = new HashMap<>();
        if (!isAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        Optional<UpdateAnnouncement> opt = announcementRepository.findById(id);
        if (opt.isEmpty()) {
            return R.notFound("公告不存在");
        }
        if (announcement.getTitle() == null || announcement.getTitle().isBlank()) {
            return R.badRequest("标题不能为空");
        }
        UpdateAnnouncement existing = opt.get();
        existing.setTitle(announcement.getTitle());
        existing.setContent(announcement.getContent());
        existing.setCategory(announcement.getCategory());
        existing.setVersion(announcement.getVersion());
        existing.setUpdatedAt(LocalDateTime.now());
        announcementRepository.save(existing);
        response.put("message", "公告更新成功");
        return R.ok(response);
    }

    /** 管理端：删除公告 */
    @EncryptedApi
    @PostMapping("/delete/{id}")
    public R<Map<String, Object>> delete(
            @RequestHeader("X-Username") String username,
            @PathVariable Long id) {
        Map<String, Object> response = new HashMap<>();
        if (!isAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        if (!announcementRepository.existsById(id)) {
            return R.notFound("公告不存在");
        }
        announcementRepository.deleteById(id);
        response.put("message", "公告删除成功");
        return R.ok(response);
    }
}
