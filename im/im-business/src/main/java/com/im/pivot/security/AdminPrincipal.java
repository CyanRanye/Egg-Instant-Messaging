package com.im.pivot.security;

import java.util.Set;

/**
 * 管理端当前操作者。
 *
 * <p>由 {@code AdminAuthInterceptor} 验签并校验角色后构造，写入 request attribute；
 * Controller 通过 {@code @CurrentAdmin} 注入操作者，不直接读 {@code X-Username} 头。</p>
 *
 * <p>{@code permissions} / {@code menuKeys} 供控制台动态路由使用，当前为空集合。</p>
 */
public record AdminPrincipal(
        Long userId,
        String username,
        boolean superAdmin,
        Set<String> permissions,
        Set<String> menuKeys) {

    /**
     * attribute key 收敛在这里，避免魔法字符串散落各处
     */
    public static final String ATTRIBUTE = AdminPrincipal.class.getName();

    public AdminPrincipal {
        permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
        menuKeys = menuKeys == null ? Set.of() : Set.copyOf(menuKeys);
    }

    /**
     * 当前阶段只有超级管理员能进入控制台，权限集合留空表示全量
     */
    public static AdminPrincipal superAdmin(Long userId, String username) {
        return new AdminPrincipal(userId, username, true, Set.of(), Set.of());
    }
}
