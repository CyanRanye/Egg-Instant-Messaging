package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.pivot.service.AdminUserService;
import com.im.pivot.entity.User;
import com.im.pivot.util.TokenCookieUtil;
import com.im.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.HashMap;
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
    private final TokenCookieUtil tokenCookieUtil;

    // 超级管理员登录
    @PostMapping("/adminLogin")
    @EncryptedApi
    public R<Map<String, Object>> adminLogin(@RequestBody User user,
                                             HttpServletRequest request,
                                             HttpServletResponse response) {
        Map<String, Object> responseBody = new HashMap<>();
        Map<String, String> tokens = adminUserService.adminLogin(user.getUsername(), user.getPassword());

        if (tokens != null) {
            // refreshToken 不下发到响应体，改存 HttpOnly Cookie（XSS 不可读）
            tokenCookieUtil.setRefreshTokenCookie(response, request, tokens.get("refreshToken"));
            responseBody.put("message", "控制台登录成功");
            responseBody.put("accessToken", tokens.get("accessToken"));
            return R.ok(responseBody);
        } else {
            return R.unauthorized("控制台登录失败");
        }
    }

    // 获取所有用户信息（排除敏感字段）
    @GetMapping
    @EncryptedApi
    public R<List<Map<String, Object>>> getAllUsers(
            @RequestHeader("X-Username") String username) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }

        List<Map<String, Object>> users = adminUserService.getAllUsers();
        return R.ok(users);
    }

    // 添加新员工
    @PostMapping("/addEmployee")
    @EncryptedApi
    public R<Map<String, Object>> addEmployee(
            @RequestHeader("X-Username") String username,
            @RequestBody User newUser) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }

        Map<String, Object> response = new HashMap<>();
        try {
            User savedUser = adminUserService.addEmployee(newUser);
            response.put("message", "用户添加成功");
            response.put("user", savedUser);
            return R.ok(response);
        } catch (Exception e) {
            return R.badRequest(e.getMessage());
        }
    }

    // 删除员工
    @PostMapping("/delete/{userId}")
    @EncryptedApi
    public R<Map<String, Object>> deleteEmployee(
            @RequestHeader("X-Username") String username,
            @PathVariable Long userId) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }

        Map<String, Object> response = new HashMap<>();
        try {
            adminUserService.deleteEmployee(userId);
            response.put("message", "用户删除成功");
            return R.ok(response);
        } catch (Exception e) {
            return R.badRequest(e.getMessage());
        }
    }

    // 更新员工信息
    @PostMapping("/{userId}")
    @EncryptedApi
    public R<Map<String, Object>> updateEmployee(
            @RequestHeader("X-Username") String username,
            @PathVariable Long userId,
            @RequestBody Map<String, Object> updates) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }

        Map<String, Object> response = new HashMap<>();
        try {
            User updatedUser = adminUserService.updateEmployee(userId, updates);
            response.put("message", "用户信息更新成功");
            response.put("user", updatedUser);
            return R.ok(response);
        } catch (Exception e) {
            return R.badRequest(e.getMessage());
        }
    }
    // 设置/取消超级管理员权限
    @PostMapping("/{userId}/admin")
    @EncryptedApi
    public R<Map<String, Object>> setAdminStatus(
            @RequestHeader("X-Username") String username,
            @PathVariable Long userId,
            @RequestBody Map<String, Boolean> request) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }

        Map<String, Object> response = new HashMap<>();
        try {
            Boolean isSuperAdmin = request.get("isSuperAdmin");
            User updatedUser = adminUserService.setAdminStatus(userId, isSuperAdmin);
            response.put("message", "超级管理员权限更新成功");
            response.put("user", updatedUser);
            return R.ok(response);
        } catch (Exception e) {
            return R.badRequest(e.getMessage());
        }
    }
    // 获取控制台统计数据
    @GetMapping("/dashboard")
    @EncryptedApi
    public R<Map<String, Object>> getDashboardData(
            @RequestHeader("X-Username") String username) {
        if (!adminUserService.isSuperAdmin(username)) {
            return R.forbidden("无权限访问");
        }

        Map<String, Object> dashboardData = adminUserService.getDashboardData();
        return R.ok(dashboardData);
    }
}