package com.im.pivot.controller;

import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.dto.AnnouncementDTO;
import com.im.pivot.entity.Announcement;
import com.im.pivot.service.AnnouncementService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户端平台公告控制器（只读）。
 *
 * <p>与 {@link AdminAnnouncementController} 分开定义，不共用请求路径与接口方法；
 * 接口方法仅使用 POST（列表、详情），增删改只存在于管理端。</p>
 */
@RestController
@RequestMapping("/api/announcements")
@RequiredArgsConstructor
public class AnnouncementController {

    private final AnnouncementService announcementService;

    /** 公告分页列表，请求页码从 1 开始 */
    @PostMapping("/page")
    public R<PageResult<Announcement>> page(@RequestBody(required = false) AnnouncementDTO.Query query) {
        int page = query == null || query.page() == null ? 1 : query.page();
        int size = query == null || query.size() == null ? 10 : query.size();
        String tag = query == null ? null : query.tag();
        String keyword = query == null ? null : query.keyword();
        return R.ok(announcementService.page(tag, keyword, page - 1, size));
    }

    /** 公告详情 */
    @PostMapping("/detail")
    public R<Announcement> detail(@RequestBody(required = false) AnnouncementDTO.IdOp payload) {
        if (payload == null || payload.id() == null) {
            return R.badRequest("公告 ID 不能为空");
        }
        return R.ok(announcementService.get(payload.id()));
    }
}
