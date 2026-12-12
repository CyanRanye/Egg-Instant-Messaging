package com.im.pivot.service;

import com.im.common.result.PageResult;
import com.im.pivot.dto.AdminLoginRequest;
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
     * 管理员登录：校验密码与控制台管理员身份
     */
    Map<String, Object> login(AdminLoginRequest loginRequest,
                                     HttpServletRequest request,
                                     HttpServletResponse response);

    /**
     * 管理端：服务端分页获取用户信息。
     *
     * <p>只查当前页，在线状态与 IP 属地各用一次批量 Redis 读取，
     * 避免「全表 × 每用户 2 次 Redis」的固定开销。</p>
     *
     * @param keyword      账户号/昵称模糊搜索，空表示不过滤
     * @param sortField    排序字段白名单：id / username(昵称) / level / joinDate
     * @param sortDirection asc / desc
     */
    PageResult<Map<String, Object>> listUsersForAdmin(String operator, int page, int size, String keyword,
                                                      String sortField, String sortDirection);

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
     * 管理端：控制台统计数据
     */
    Map<String, Object> dashboardForAdmin(String operator);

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
     * 汇总控制台统计数据（用户量/在线/年龄/性别/地区/注册时间分布）
     */
    Map<String, Object> getDashboardData();
}
