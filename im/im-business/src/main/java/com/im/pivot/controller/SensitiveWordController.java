package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.entity.SensitiveWord;
import com.im.pivot.security.AdminPrincipal;
import com.im.pivot.security.CurrentAdmin;
import com.im.pivot.service.SensitiveWordAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 管理端敏感词词表控制器
 * 分页查看 / 新增 / 启停 / 删除，需超级管理员权限；
 * 任一变更会立即在本节点重建词表并广播其它业务节点。
 */
@RestController
@RequestMapping("/api/admin/sensitive-words")
@RequiredArgsConstructor
public class SensitiveWordController {
    private final SensitiveWordAdminService sensitiveWordAdminService;

    /**
     * 分页查询词表（包含停用词条）
     */
    @EncryptedApi
    @GetMapping("/page")
    public R<PageResult<SensitiveWord>> page(@CurrentAdmin AdminPrincipal admin,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int size) {
        return R.ok(sensitiveWordAdminService.page(admin.username(), page, size));
    }

    /**
     * 新增敏感词
     */
    @EncryptedApi
    @PostMapping
    public R<SensitiveWord> add(@CurrentAdmin AdminPrincipal admin,
                                @RequestBody SensitiveWord body) {
        return R.created("敏感词已添加", sensitiveWordAdminService.add(admin.username(), body));
    }

    /**
     * 启用 / 停用敏感词
     */
    @EncryptedApi
    @PostMapping("/{id}/enabled")
    public R<SensitiveWord> setEnabled(@CurrentAdmin AdminPrincipal admin,
                                       @PathVariable Long id,
                                       @RequestParam boolean enabled) {
        return R.ok(enabled ? "敏感词已启用" : "敏感词已停用",
                sensitiveWordAdminService.setEnabled(admin.username(), id, enabled));
    }

    /**
     * 删除敏感词
     */
    @EncryptedApi
    @PostMapping("/delete/{id}")
    public R<Void> delete(@CurrentAdmin AdminPrincipal admin,
                          @PathVariable Long id) {
        sensitiveWordAdminService.delete(admin.username(), id);
        return R.ok("敏感词已删除", null);
    }
}
