package com.im.pivot.service;

import com.im.pivot.entity.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.*;

/**
 * 管理员用户服务
 */
public interface AdminUserService {
    /**
     * 超级管理员登录
     */
    Map<String, String> adminLogin(String username, String password);

    /**
     * 检查是否为超级管理员
     */
    boolean isSuperAdmin(String username);

    /**
     * 超级管理员登录：签发 token 并写入 HttpOnly refreshToken Cookie
     */
    Map<String, Object> login(User user,
                                     HttpServletRequest request,
                                     HttpServletResponse response);

    /**
     * 管理端：获取所有用户信息（含权限校验）
     */
    List<Map<String, Object>> listUsersForAdmin(String operator);

    /**
     * 管理端：添加新员工
     */
    Map<String, Object> addEmployeeForAdmin(String operator, User newUser);

    /**
     * 管理端：删除员工
     */
    Map<String, Object> deleteEmployeeForAdmin(String operator, Long userId);

    /**
     * 管理端：修改员工信息
     */
    Map<String, Object> updateEmployeeForAdmin(String operator, Long userId,
                                                      Map<String, Object> updates);

    /**
     * 管理端：设置/取消超级管理员权限
     */
    Map<String, Object> setAdminStatusForAdmin(String operator, Long userId, Boolean isSuperAdmin);

    /**
     * 管理端：控制台统计数据
     */
    Map<String, Object> dashboardForAdmin(String operator);

    /**
     * 获取所有用户信息（排除敏感字段）
     */
    List<Map<String, Object>> getAllUsers();

    /**
     * 添加新用户
     */
    User addEmployee(User newUser);

    /**
     * 删除用户
     */
    void deleteEmployee(Long userId);

    /**
     * 修改用户信息
     */
    User updateEmployee(Long userId, Map<String, Object> updates);

    /**
     * 设置/取消超级管理员权限
     */
    User setAdminStatus(Long userId, Boolean isSuperAdmin);

    /**
     * 汇总控制台统计数据（用户量/在线/年龄/性别/地区/注册时间分布）
     */
    Map<String, Object> getDashboardData();
}
