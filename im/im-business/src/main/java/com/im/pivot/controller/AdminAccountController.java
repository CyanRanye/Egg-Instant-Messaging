package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.R;
import com.im.pivot.security.AdminPrincipal;
import com.im.pivot.security.CurrentAdmin;
import com.im.pivot.service.AdminAccountService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 控制台管理员管理与菜单授权，仅超管可见（对应菜单 super_only = 1）。
 *
 * <p>新增管理员从 users 里选人，不创建账号、不设密码；登录仍走 users 的账号密码。</p>
 */
@RestController
@RequestMapping("/api/admin/admins")
@RequiredArgsConstructor
public class AdminAccountController {

    private final AdminAccountService adminAccountService;

    /**
     * 管理员列表
     */
    @GetMapping
    @EncryptedApi
    public R<List<AdminAccountService.AdminView>> list() {
        return R.ok(adminAccountService.list());
    }

    /**
     * 可新增为管理员的用户候选
     */
    @GetMapping("/candidates")
    @EncryptedApi
    public R<List<Map<String, Object>>> candidates(@RequestParam(required = false) String keyword) {
        return R.ok(adminAccountService.candidates(keyword));
    }

    /**
     * 新增管理员
     */
    @PostMapping
    @EncryptedApi
    public R<AdminAccountService.AdminView> add(@CurrentAdmin AdminPrincipal admin,
                                                @RequestBody Map<String, Object> body) {
        Long userId = toLong(body.get("userId"));
        boolean isSuper = Boolean.TRUE.equals(body.get("isSuper"));
        String remark = body.get("remark") == null ? null : String.valueOf(body.get("remark"));
        return R.created("管理员已添加", adminAccountService.add(admin.username(), userId, isSuper, remark));
    }

    /**
     * 修改管理员：超管标记、启用状态、备注
     */
    @PostMapping("/{id}")
    @EncryptedApi
    public R<AdminAccountService.AdminView> update(@CurrentAdmin AdminPrincipal admin,
                                                   @PathVariable Long id,
                                                   @RequestBody Map<String, Object> body) {
        Boolean isSuper = body.get("isSuper") == null ? null : Boolean.TRUE.equals(body.get("isSuper"));
        Integer status = body.get("status") == null ? null : toInt(body.get("status"));
        String remark = body.get("remark") == null ? null : String.valueOf(body.get("remark"));
        return R.ok("管理员已保存", adminAccountService.update(admin.username(), id, isSuper, status, remark));
    }

    /**
     * 移除管理员身份
     */
    @PostMapping("/delete/{id}")
    @EncryptedApi
    public R<Void> delete(@CurrentAdmin AdminPrincipal admin, @PathVariable Long id) {
        adminAccountService.delete(admin.username(), id);
        return R.ok("管理员已移除", null);
    }

    /**
     * 已授权的菜单 id
     */
    @GetMapping("/{id}/menus")
    @EncryptedApi
    public R<List<Long>> grantedMenus(@PathVariable Long id) {
        return R.ok(adminAccountService.grantedMenuIds(id));
    }

    /**
     * 保存授权（全量替换）
     */
    @PostMapping("/{id}/menus")
    @EncryptedApi
    public R<Void> grant(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        List<Long> menuIds = toLongList(body.get("menuIds"));
        adminAccountService.grant(id, menuIds);
        return R.ok("权限已保存", null);
    }
    private Long toLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(String.valueOf(value));
    }

    private Integer toInt(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return Integer.parseInt(String.valueOf(value));
    }

    /**
     * 缺失时返回 null，与"空数组表示清空授权"区分开
     */
    private List<Long> toLongList(Object value) {
        if (!(value instanceof List<?> list)) {
            return null;
        }
        return list.stream()
                .map(this::toLong)
                .filter(java.util.Objects::nonNull)
                .toList();
    }
}
