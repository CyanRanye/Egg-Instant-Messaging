package com.im.pivot.controller;

import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.dto.AnnouncementDTO;
import com.im.pivot.entity.Announcement;
import com.im.pivot.security.AdminPrincipal;
import com.im.pivot.security.CurrentAdmin;
import com.im.pivot.service.AnnouncementService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 管理端平台公告控制器。
 *
 * <p>与普通用户端控制器完全独立，即使查询接口功能相同也不复用；
 * 接口方法仅使用 GET / POST。</p>
 */
@RestController
@RequestMapping("/api/admin/announcements")
@RequiredArgsConstructor
public class AdminAnnouncementController {

    private final AnnouncementService announcementService;

    /** 分页查询（0 基页码） */
    @GetMapping("/page")
    public R<PageResult<Announcement>> page(@CurrentAdmin AdminPrincipal admin,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "10") int size,
                                            @RequestParam(required = false) String tag,
                                            @RequestParam(required = false) String keyword) {
        return R.ok(announcementService.page(tag, keyword, page, size));
    }

    /** 公告详情 */
    @GetMapping("/{id}")
    public R<Announcement> get(@CurrentAdmin AdminPrincipal admin, @PathVariable Long id) {
        return R.ok(announcementService.get(id));
    }

    /** 新增公告：发布人取当前管理员账户号 */
    @PostMapping("/create")
    public R<Announcement> create(@CurrentAdmin AdminPrincipal admin,
                                  @RequestBody(required = false) AnnouncementDTO.Create payload) {
        return R.created("公告已发布", announcementService.create(admin.username(), payload));
    }

    /** 修改公告（发布时间与发布人保持不变） */
    @PostMapping("/update")
    public R<Announcement> update(@CurrentAdmin AdminPrincipal admin,
                                  @RequestBody(required = false) AnnouncementDTO.Update payload) {
        return R.ok("公告已更新", announcementService.update(payload));
    }

    /** 删除公告 */
    @PostMapping("/delete/{id}")
    public R<Void> delete(@CurrentAdmin AdminPrincipal admin, @PathVariable Long id) {
        announcementService.delete(id);
        return R.ok("公告已删除", null);
    }
}
