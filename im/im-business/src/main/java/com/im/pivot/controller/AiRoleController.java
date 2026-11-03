package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.entity.AiRole;
import com.im.pivot.security.AdminPrincipal;
import com.im.pivot.security.CurrentAdmin;
import com.im.pivot.service.AiRoleService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;


/**
 * 管理端 AI 角色控制器。
 *
 * <p>只给管理控制台用，普通用户拿不到：每个接口的超级管理员校验都在服务层完成，
 * 提示词属于「能决定 AI 输出什么」的配置，泄露给用户等于把护栏交出去。</p>
 */
@RestController
@RequestMapping("/api/admin/ai-roles")
@RequiredArgsConstructor
public class AiRoleController {

    private final AiRoleService aiRoleService;

    /** 分页查询（含停用角色） */
    @EncryptedApi
    @GetMapping("/page")
    public R<PageResult<AiRole>> page(
            @CurrentAdmin AdminPrincipal admin,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return R.ok(aiRoleService.page(admin.username(), page, size));
    }

    /**
     * 模型下拉数据源在 AiModelController#list（/api/ai/models/list），
     * 角色页与对话页共用，这里不单独提供
     */

    /** 新增角色 */
    @EncryptedApi
    @PostMapping
    public R<AiRole> create(@CurrentAdmin AdminPrincipal admin,
                            @RequestBody AiRole body) {
        return R.created("创建成功", aiRoleService.create(admin.username(), body));
    }

    /** 编辑角色 */
    @EncryptedApi
    @PostMapping("/{id}")
    public R<AiRole> update(@CurrentAdmin AdminPrincipal admin,
                            @PathVariable Long id,
                            @RequestBody AiRole body) {
        return R.ok("保存成功", aiRoleService.update(admin.username(), id, body));
    }

    /** 启用 / 停用 */
    @EncryptedApi
    @PostMapping("/{id}/status")
    public R<AiRole> setStatus(@CurrentAdmin AdminPrincipal admin,
                               @PathVariable Long id,
                               @RequestParam int status) {
        return R.ok(status == AiRole.STATUS_ENABLED ? "已启用" : "已停用",
                aiRoleService.setStatus(admin.username(), id, status));
    }

    /** 删除 */
    @EncryptedApi
    @PostMapping("/delete/{id}")
    public R<Void> delete(@CurrentAdmin AdminPrincipal admin,
                          @PathVariable Long id) {
        aiRoleService.delete(admin.username(), id);
        return R.ok("删除成功", null);
    }
}
