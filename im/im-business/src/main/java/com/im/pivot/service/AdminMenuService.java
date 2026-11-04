package com.im.pivot.service;

import com.im.pivot.entity.AdminMenu;

import java.util.List;

/**
 * 控制台菜单管理。
 *
 * <p>菜单同时是权限定义：{@code menuCode} 供前端渲染，{@code permCode} 供接口鉴权。
 * 菜单为扁平结构，没有父子层级。</p>
 */
public interface AdminMenuService {

    /**
     * 全部菜单，按 sort 升序
     */
    List<AdminMenu> listAll();

    /**
     * 可授权的菜单：排除仅超管可见的菜单
     */
    List<AdminMenu> listGrantable();

    /**
     * 某管理员可见的菜单。超管直接全量，普通管理员取授权记录。
     */
    List<AdminMenu> menusOf(Long adminId, boolean superAdmin);

    /**
     * 新增菜单
     */
    AdminMenu create(AdminMenu body);

    /**
     * 修改菜单
     */
    AdminMenu update(Long id, AdminMenu body);

    /**
     * 删除菜单。已被授权引用时拒绝，避免静默剥夺他人权限。
     */
    void delete(Long id);
}
