package com.im.pivot.service.impl;

import com.im.pivot.entity.AdminAccountMenu;
import com.im.pivot.entity.AdminMenu;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.repository.AdminAccountMenuRepository;
import com.im.pivot.repository.AdminMenuRepository;
import com.im.pivot.service.AdminMenuService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 控制台菜单管理实现。
 */
@Service
@RequiredArgsConstructor
public class AdminMenuServiceImpl implements AdminMenuService {

    private final AdminMenuRepository menuRepository;
    private final AdminAccountMenuRepository accountMenuRepository;

    @Override
    public List<AdminMenu> listAll() {
        return menuRepository.findAllByOrderBySortAscIdAsc();
    }

    @Override
    public List<AdminMenu> listGrantable() {
        return listAll().stream()
                .filter(this::isVisibleToGrant)
                .toList();
    }

    @Override
    public List<AdminMenu> menusOf(Long adminId, boolean superAdmin) {
        if (superAdmin) {
            return listAll().stream()
                    .filter(AdminMenu::isEnabled)
                    .toList();
        }
        List<Long> menuIds = accountMenuRepository.findByAdminUserId(adminId).stream()
                .map(AdminAccountMenu::getMenuId)
                .toList();
        if (menuIds.isEmpty()) {
            return List.of();
        }
        return menuRepository.findByIdIn(menuIds).stream()
                .filter(this::isVisibleToGrant)
                .sorted((a, b) -> {
                    int bySort = Integer.compare(
                            a.getSort() == null ? 0 : a.getSort(),
                            b.getSort() == null ? 0 : b.getSort());
                    return bySort != 0 ? bySort : Long.compare(a.getId(), b.getId());
                })
                .toList();
    }

    /**
     * 可出现在侧边栏、也可被授权的菜单：启用且非超管专属
     */
    private boolean isVisibleToGrant(AdminMenu menu) {
        return menu.isEnabled() && !Boolean.TRUE.equals(menu.getSuperOnly());
    }

    @Override
    @Transactional
    public AdminMenu create(AdminMenu body) {
        validate(body, null);
        AdminMenu menu = new AdminMenu();
        apply(menu, body);
        return menuRepository.save(menu);
    }

    @Override
    @Transactional
    public AdminMenu update(Long id, AdminMenu body) {
        AdminMenu menu = menuRepository.findById(id)
                .orElseThrow(() -> new BusinessException("菜单不存在"));
        validate(body, id);
        apply(menu, body);
        menu.setUpdatedAt(LocalDateTime.now());
        return menuRepository.save(menu);
    }

    @Override
    @Transactional
    public void delete(Long id) {
        AdminMenu menu = menuRepository.findById(id)
                .orElseThrow(() -> new BusinessException("菜单不存在"));
        long granted = accountMenuRepository.countByMenuId(id);
        if (granted > 0) {
            throw new BusinessException("该菜单已授权给 " + granted + " 位管理员，请先解除授权");
        }
        menuRepository.delete(menu);
    }

    private void apply(AdminMenu menu, AdminMenu body) {
        menu.setMenuCode(body.getMenuCode().trim());
        menu.setMenuName(body.getMenuName().trim());
        menu.setPermCode(body.getPermCode().trim());
        menu.setIcon(body.getIcon());
        menu.setSort(body.getSort() == null ? 0 : body.getSort());
        menu.setStatus(body.getStatus() == null ? 1 : body.getStatus());
        menu.setSuperOnly(body.getSuperOnly() != null && body.getSuperOnly());
    }

    private void validate(AdminMenu body, Long excludeId) {
        if (body == null || body.getMenuCode() == null || body.getMenuCode().isBlank()) {
            throw new BusinessException("菜单标识不能为空");
        }
        if (body.getMenuName() == null || body.getMenuName().isBlank()) {
            throw new BusinessException("菜单名称不能为空");
        }
        if (body.getPermCode() == null || body.getPermCode().isBlank()) {
            throw new BusinessException("权限标识不能为空");
        }

        menuRepository.findByMenuCode(body.getMenuCode().trim()).ifPresent(existing -> {
            if (!Objects.equals(existing.getId(), excludeId)) {
                throw new BusinessException("菜单标识已存在");
            }
        });
        menuRepository.findByPermCode(body.getPermCode().trim()).ifPresent(existing -> {
            if (!Objects.equals(existing.getId(), excludeId)) {
                throw new BusinessException("权限标识已存在");
            }
        });
    }
}
