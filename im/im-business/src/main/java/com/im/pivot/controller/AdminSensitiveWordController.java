package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.entity.SensitiveWord;
import com.im.pivot.service.AdminUserService;
import com.im.pivot.service.SensitiveWordAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 管理端敏感词词表控制器
 * 分页查看 / 新增 / 启停 / 删除，需超级管理员权限；
 * 任一变更会立即在本节点重建词表并广播其它业务节点。
 */
@RestController
@RequestMapping("/api/pw/sensitiveWords")
@RequiredArgsConstructor
public class AdminSensitiveWordController {
    private final AdminUserService adminUserService;
    private final SensitiveWordAdminService sensitiveWordAdminService;

    // 分页查询词表（包含停用词条）
    @EncryptedApi
    @GetMapping("/page")
    public R<PageResult<SensitiveWord>> page(
            @RequestHeader("X-Username") String username,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        return R.ok(sensitiveWordAdminService.page(page, size));
    }

    // 新增敏感词
    @EncryptedApi
    @PostMapping
    public R<SensitiveWord> add(
            @RequestHeader("X-Username") String username,
            @RequestBody SensitiveWord body) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        return sensitiveWordAdminService.add(body);
    }

    // 启用 / 停用敏感词
    @EncryptedApi
    @PostMapping("/{id}/enabled")
    public R<SensitiveWord> setEnabled(
            @RequestHeader("X-Username") String username,
            @PathVariable Long id,
            @RequestParam boolean enabled) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        return sensitiveWordAdminService.setEnabled(id, enabled);
    }

    // 删除敏感词
    @EncryptedApi
    @PostMapping("/delete/{id}")
    public R<Void> delete(
            @RequestHeader("X-Username") String username,
            @PathVariable Long id) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        return sensitiveWordAdminService.delete(id);
    }
}
