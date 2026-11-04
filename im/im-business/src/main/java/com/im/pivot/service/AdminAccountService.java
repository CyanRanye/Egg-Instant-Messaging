package com.im.pivot.service;

import com.im.pivot.entity.AdminMenu;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 控制台管理员账号与授权。
 *
 * <p>管理员身份以 admin_user 为唯一来源：{@code is_super} 决定是否拥有全部菜单，
 * 普通管理员按 admin_user_menu 授权。系统必须始终保留至少一个启用的超管。</p>
 */
public interface AdminAccountService {

    /**
     * 管理员列表项
     */
    record AdminView(Long adminId, Long userId, String username, String nickname,
                     boolean superAdmin, Integer status, String remark,
                     LocalDateTime createdAt, int menuCount) {
    }

    /**
     * 当前登录管理员及其可见菜单
     */
    record Profile(Long adminId, Long userId, String username, String nickname,
                   boolean superAdmin, List<AdminMenu> menus) {
    }

    /**
     * 当前管理员信息 + 菜单（/api/admin/me 的数据源）
     */
    Profile profileOf(String username);

    /**
     * 管理员列表
     */
    List<AdminView> list();

    /**
     * 可新增为管理员的用户候选（按账户号/昵称模糊搜索，排除已有管理身份的）
     */
    List<Map<String, Object>> candidates(String keyword);

    /**
     * 从已有用户中新增管理员
     */
    AdminView add(String operator, Long userId, Boolean isSuper, String remark);

    /**
     * 修改管理员：超管标记、启用状态、备注
     */
    AdminView update(String operator, Long adminId, Boolean isSuper, Integer status, String remark);

    /**
     * 移除管理员身份
     */
    void delete(String operator, Long adminId);

    /**
     * 某管理员已授权的菜单 id
     */
    List<Long> grantedMenuIds(Long adminId);

    /**
     * 保存授权（全量替换）
     */
    void grant(Long adminId, List<Long> menuIds);
}
