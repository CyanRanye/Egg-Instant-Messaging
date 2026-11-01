package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.R;
import com.im.pivot.entity.User;
import com.im.pivot.service.AdminUserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 管理员用户控制器
 */
@RestController
@RequestMapping("/api/pw/users")
@RequiredArgsConstructor
public class AdminUserController {
    private final AdminUserService adminUserService;

    /**
     * 超级管理员登录
     */
    @PostMapping("/adminLogin")
    @EncryptedApi
    public R<Map<String, Object>> adminLogin(@RequestBody User user,
                                             HttpServletRequest request,
                                             HttpServletResponse response) {
        return R.ok(adminUserService.login(user, request, response));
    }

    /**
     * 获取所有用户信息（排除敏感字段）
     */
    @GetMapping
    @EncryptedApi
    public R<List<Map<String, Object>>> getAllUsers(@RequestHeader("X-Username") String username) {
        return R.ok(adminUserService.listUsersForAdmin(username));
    }

    /**
     * 添加新员工
     */
    @PostMapping("/addEmployee")
    @EncryptedApi
    public R<Map<String, Object>> addEmployee(@RequestHeader("X-Username") String username,
                                              @RequestBody User newUser) {
        return R.ok(adminUserService.addEmployeeForAdmin(username, newUser));
    }

    /**
     * 删除员工
     */
    @PostMapping("/delete/{userId}")
    @EncryptedApi
    public R<Map<String, Object>> deleteEmployee(@RequestHeader("X-Username") String username,
                                                 @PathVariable Long userId) {
        return R.ok(adminUserService.deleteEmployeeForAdmin(username, userId));
    }

    /**
     * 更新员工信息
     */
    @PostMapping("/{userId}")
    @EncryptedApi
    public R<Map<String, Object>> updateEmployee(@RequestHeader("X-Username") String username,
                                                 @PathVariable Long userId,
                                                 @RequestBody Map<String, Object> updates) {
        return R.ok(adminUserService.updateEmployeeForAdmin(username, userId, updates));
    }

    /**
     * 设置/取消超级管理员权限
     */
    @PostMapping("/{userId}/admin")
    @EncryptedApi
    public R<Map<String, Object>> setAdminStatus(@RequestHeader("X-Username") String username,
                                                 @PathVariable Long userId,
                                                 @RequestBody Map<String, Boolean> request) {
        return R.ok(adminUserService.setAdminStatusForAdmin(username, userId, request.get("isSuperAdmin")));
    }

    /**
     * 获取控制台统计数据
     */
    @GetMapping("/dashboard")
    @EncryptedApi
    public R<Map<String, Object>> getDashboardData(@RequestHeader("X-Username") String username) {
        return R.ok(adminUserService.dashboardForAdmin(username));
    }
}
