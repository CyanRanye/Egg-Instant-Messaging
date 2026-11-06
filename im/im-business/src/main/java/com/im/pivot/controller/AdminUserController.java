package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.entity.User;
import com.im.pivot.security.AdminPrincipal;
import com.im.pivot.security.CurrentAdmin;
import com.im.pivot.service.AdminUserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

/**
 * 管理员用户控制器
 */
@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
public class AdminUserController {
    private final AdminUserService adminUserService;

    /**
     * 超级管理员登录（唯一不需要管理员身份的接口，已在拦截器中排除）
     */
    @PostMapping("/login")
    @EncryptedApi
    public R<Map<String, Object>> adminLogin(@RequestBody User user,
                                             HttpServletRequest request,
                                             HttpServletResponse response) {
        return R.ok(adminUserService.login(user, request, response));
    }

    /**
     * 分页获取用户信息（排除敏感字段）
     *
     * <p>默认每页 50 条、上限 100；keyword 为空表示不过滤。</p>
     */
    @GetMapping
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> getAllUsers(@CurrentAdmin AdminPrincipal admin,
                                                          @RequestParam(defaultValue = "1") int page,
                                                          @RequestParam(defaultValue = "50") int size,
                                                          @RequestParam(required = false) String keyword,
                                                          @RequestParam(required = false) String sortField,
                                                          @RequestParam(required = false) String sortDirection) {
        return R.ok(adminUserService.listUsersForAdmin(admin.username(), page, size, keyword,
                sortField, sortDirection));
    }

    /**
     * 添加新用户
     */
    @PostMapping("/addEmployee")
    @EncryptedApi
    public R<Map<String, Object>> addEmployee(@CurrentAdmin AdminPrincipal admin,
                                              @RequestBody User newUser) {
        return R.ok(adminUserService.addEmployeeForAdmin(admin.username(), newUser));
    }

    /**
     * 删除用户
     */
    @PostMapping("/delete/{userId}")
    @EncryptedApi
    public R<Map<String, Object>> deleteEmployee(@CurrentAdmin AdminPrincipal admin,
                                                 @PathVariable Long userId) {
        return R.ok(adminUserService.deleteEmployeeForAdmin(admin.username(), userId));
    }

    /**
     * 修改用户信息
     */
    @PostMapping("/{userId}")
    @EncryptedApi
    public R<Map<String, Object>> updateEmployee(@CurrentAdmin AdminPrincipal admin,
                                                 @PathVariable Long userId,
                                                 @RequestBody Map<String, Object> updates) {
        return R.ok(adminUserService.updateEmployeeForAdmin(admin.username(), userId, updates));
    }

    /**
     * 获取控制台统计数据
     */
    @GetMapping("/dashboard")
    @EncryptedApi
    public R<Map<String, Object>> getDashboardData(@CurrentAdmin AdminPrincipal admin) {
        return R.ok(adminUserService.dashboardForAdmin(admin.username()));
    }
}
