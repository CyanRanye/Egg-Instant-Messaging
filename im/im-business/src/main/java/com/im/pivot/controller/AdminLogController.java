package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.dto.AdminLogContent;
import com.im.pivot.dto.AdminLogModuleView;
import com.im.pivot.dto.AdminLogWindowView;
import com.im.pivot.security.AdminPrincipal;
import com.im.pivot.security.CurrentAdmin;
import com.im.pivot.service.AdminLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

/**
 * 控制台「日志查询」接口
 */
@RestController
@RequestMapping("/api/admin/logs")
@RequiredArgsConstructor
public class AdminLogController {

    /** 与 admin_menu.perm_code 对应 */
    private static final String PERM = "admin:log";

    private final AdminLogService adminLogService;

    /**
     * 模块概览：开关状态、可用日期、今天已有窗口
     */
    @GetMapping("/modules")
    public R<List<AdminLogModuleView>> modules(@CurrentAdmin AdminPrincipal admin) {
        if (!allowed(admin)) {
            return R.forbidden("无权查看服务器日志");
        }
        return R.ok(adminLogService.modules());
    }

    /**
     * 某模块某天三个窗口是否存在日志
     */
    @GetMapping("/windows")
    public R<List<AdminLogWindowView>> windows(@CurrentAdmin AdminPrincipal admin,
                                               @RequestParam String module,
                                               @RequestParam String date) {
        if (!allowed(admin)) {
            return R.forbidden("无权查看服务器日志");
        }
        return R.ok(adminLogService.windows(module, date));
    }

    /**
     * 读取某模块某天某窗口的日志内容
     *
     * @param mode tail=末尾 N 行（默认）、before=向上翻页、since=追尾增量
     */
    @GetMapping("/content")
    public R<AdminLogContent> content(@CurrentAdmin AdminPrincipal admin,
                                      @RequestParam String module,
                                      @RequestParam String date,
                                      @RequestParam int window,
                                      @RequestParam(defaultValue = "tail") String mode,
                                      @RequestParam(defaultValue = "0") long offset,
                                      @RequestParam(defaultValue = "0") int limit) {
        if (!allowed(admin)) {
            return R.forbidden("无权查看服务器日志");
        }
        return R.ok(adminLogService.read(module, date, window, mode, offset, limit));
    }

    private boolean allowed(AdminPrincipal admin) {
        return admin.superAdmin() || admin.permissions().contains(PERM);
    }
}
