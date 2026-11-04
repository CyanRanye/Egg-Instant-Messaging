package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.R;
import com.im.pivot.entity.AdminMenu;
import com.im.pivot.service.AdminMenuService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 控制台菜单管理，仅超管可见（对应菜单 super_only = 1）。
 */
@RestController
@RequestMapping("/api/admin/menus")
@RequiredArgsConstructor
public class AdminMenuController {

    private final AdminMenuService adminMenuService;

    /**
     * 全部菜单（含仅超管可见项）
     */
    @GetMapping
    @EncryptedApi
    public R<List<AdminMenu>> list() {
        return R.ok(adminMenuService.listAll());
    }

    /**
     * 可授权菜单：权限配置页用，排除仅超管可见项
     */
    @GetMapping("/grantable")
    @EncryptedApi
    public R<List<AdminMenu>> grantable() {
        return R.ok(adminMenuService.listGrantable());
    }

    /**
     * 新增菜单
     */
    @PostMapping
    @EncryptedApi
    public R<AdminMenu> create(@RequestBody AdminMenu body) {
        return R.created("菜单已创建", adminMenuService.create(body));
    }

    /**
     * 修改菜单
     */
    @PostMapping("/{id}")
    @EncryptedApi
    public R<AdminMenu> update(@PathVariable Long id, @RequestBody AdminMenu body) {
        return R.ok("菜单已保存", adminMenuService.update(id, body));
    }

    /**
     * 删除菜单：被授权引用时拒绝
     */
    @PostMapping("/delete/{id}")
    @EncryptedApi
    public R<Void> delete(@PathVariable Long id) {
        adminMenuService.delete(id);
        return R.ok("菜单已删除", null);
    }
}
