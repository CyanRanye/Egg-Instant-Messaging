package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.entity.AiRole;
import com.im.pivot.service.AiRoleService;
import com.im.pivot.service.AdminUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;


/**
 * 管理端 AI 角色控制器。
 *
 * <p>只给管理控制台用，普通用户拿不到：每个接口先做超级管理员校验，
 * 提示词属于「能决定 AI 输出什么」的配置，泄露给用户等于把护栏交出去。</p>
 */
@RestController
@RequestMapping("/api/pw/aiRoles")
@RequiredArgsConstructor
public class AiRoleController {

    private final AdminUserService adminUserService;
    private final AiRoleService aiRoleService;

    /** 分页查询（含停用角色） */
    @EncryptedApi
    @GetMapping("/page")
    public R<PageResult<AiRole>> page(
            @RequestHeader("X-Username") String username,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        return R.ok(aiRoleService.page(page, size));
    }

    // 模型下拉数据源在 AiModelController#list（/api/ai/models/list），
    // 角色页与对话页共用，这里不再单独提供一份

    /** 新增角色 */
    @EncryptedApi
    @PostMapping
    public R<AiRole> create(@RequestHeader("X-Username") String username,
                            @RequestBody AiRole body) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        return aiRoleService.create(body);
    }

    /** 编辑角色 */
    @EncryptedApi
    @PostMapping("/{id}")
    public R<AiRole> update(@RequestHeader("X-Username") String username,
                            @PathVariable Long id,
                            @RequestBody AiRole body) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        return aiRoleService.update(id, body);
    }

    /** 启用 / 停用 */
    @EncryptedApi
    @PostMapping("/{id}/status")
    public R<AiRole> setStatus(@RequestHeader("X-Username") String username,
                               @PathVariable Long id,
                               @RequestParam int status) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        return aiRoleService.setStatus(id, status);
    }

    /** 删除 */
    @EncryptedApi
    @PostMapping("/delete/{id}")
    public R<Void> delete(@RequestHeader("X-Username") String username,
                          @PathVariable Long id) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }
        return aiRoleService.delete(id);
    }
}
