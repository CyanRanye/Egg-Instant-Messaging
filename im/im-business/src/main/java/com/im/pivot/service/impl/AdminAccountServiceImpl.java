package com.im.pivot.service.impl;

import com.im.pivot.entity.AdminAccount;
import com.im.pivot.entity.AdminAccountMenu;
import com.im.pivot.entity.AdminMenu;
import com.im.pivot.entity.User;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.repository.AdminAccountMenuRepository;
import com.im.pivot.repository.AdminAccountRepository;
import com.im.pivot.repository.AdminMenuRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.AdminAccountService;
import com.im.pivot.service.AdminMenuService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 控制台管理员账号与授权实现。
 */
@Service
@RequiredArgsConstructor
public class AdminAccountServiceImpl implements AdminAccountService {

    private final AdminAccountRepository accountRepository;
    private final AdminAccountMenuRepository accountMenuRepository;
    private final AdminMenuRepository menuRepository;
    private final UserRepository userRepository;
    private final AdminMenuService adminMenuService;

    @Override
    public Profile profileOf(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new BusinessException("用户不存在"));
        AdminAccount account = accountRepository.findByUserId(user.getId())
                .orElseThrow(() -> new BusinessException("当前账号不是控制台管理员"));

        boolean superAdmin = Boolean.TRUE.equals(account.getIsSuper());
        List<AdminMenu> menus = adminMenuService.menusOf(account.getId(), superAdmin);
        return new Profile(account.getId(), user.getId(), user.getUsername(),
                user.getDisplayName(), superAdmin, menus);
    }

    @Override
    public List<AdminView> list() {
        List<AdminAccount> accounts = accountRepository.findAllByOrderByIdAsc();
        if (accounts.isEmpty()) {
            return List.of();
        }
        List<Long> userIds = accounts.stream().map(AdminAccount::getUserId).toList();
        Map<Long, User> users = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, user -> user));
        long totalMenus = menuRepository.count();

        return accounts.stream().map(account -> {
            User user = users.get(account.getUserId());
            boolean superAdmin = Boolean.TRUE.equals(account.getIsSuper());
            int menuCount = superAdmin
                    ? (int) totalMenus
                    : accountMenuRepository.findByAdminUserId(account.getId()).size();
            return new AdminView(account.getId(), account.getUserId(),
                    user == null ? "未知用户" : user.getUsername(),
                    user == null ? "未知用户" : user.getDisplayName(),
                    superAdmin, account.getStatus(), account.getRemark(),
                    account.getCreatedAt(), menuCount);
        }).toList();
    }

    @Override
    public List<Map<String, Object>> candidates(String keyword) {
        String query = keyword == null ? "" : keyword.trim();
        List<User> users = userRepository.searchUsersByKeyword(query, PageRequest.of(0, 20)).getContent();
        Set<Long> existing = accountRepository.findAllByOrderByIdAsc().stream()
                .map(AdminAccount::getUserId)
                .collect(Collectors.toSet());

        return users.stream()
                .filter(user -> !existing.contains(user.getId()))
                .map(user -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("userId", user.getId());
                    item.put("username", user.getUsername());
                    item.put("nickname", user.getDisplayName());
                    return item;
                })
                .toList();
    }

    @Override
    @Transactional
    public AdminView add(String operator, Long userId, Boolean isSuper, String remark) {
        if (userId == null) {
            throw new BusinessException("请选择要添加的用户");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException("用户不存在"));
        if (accountRepository.findByUserId(userId).isPresent()) {
            throw new BusinessException("该用户已是控制台管理员");
        }

        AdminAccount account = new AdminAccount();
        account.setUserId(userId);
        account.setIsSuper(Boolean.TRUE.equals(isSuper));
        account.setStatus(1);
        account.setRemark(remark);
        account.setCreatedBy(currentAdminId(operator));
        accountRepository.save(account);
        return toView(account, user);
    }

    @Override
    @Transactional
    public AdminView update(String operator, Long adminId, Boolean isSuper,
                            Integer status, String remark) {
        AdminAccount account = requireAccount(adminId);
        boolean wasSuper = Boolean.TRUE.equals(account.getIsSuper());
        boolean willSuper = isSuper == null ? wasSuper : isSuper;
        int willStatus = status == null ? account.getStatus() : status;

        if (isSelf(operator, account) && (!willSuper || willStatus != 1)) {
            throw new BusinessException("不能停用或降级当前登录的管理员");
        }
        if (wasSuper && (!willSuper || willStatus != 1)) {
            ensureSuperAdminRemains();
        }

        account.setIsSuper(willSuper);
        account.setStatus(willStatus);
        if (remark != null) {
            account.setRemark(remark);
        }
        account.setUpdatedAt(LocalDateTime.now());
        accountRepository.save(account);

        User user = userRepository.findById(account.getUserId()).orElse(null);
        return toView(account, user);
    }

    @Override
    @Transactional
    public void delete(String operator, Long adminId) {
        AdminAccount account = requireAccount(adminId);
        if (isSelf(operator, account)) {
            throw new BusinessException("不能移除当前登录的管理员");
        }
        if (Boolean.TRUE.equals(account.getIsSuper())
                && account.getStatus() != null && account.getStatus() == 1) {
            ensureSuperAdminRemains();
        }
        accountMenuRepository.deleteByAdminUserId(adminId);
        accountRepository.delete(account);
    }

    @Override
    public List<Long> grantedMenuIds(Long adminId) {
        requireAccount(adminId);
        return accountMenuRepository.findByAdminUserId(adminId).stream()
                .map(AdminAccountMenu::getMenuId)
                .toList();
    }

    @Override
    @Transactional
    public void grant(Long adminId, List<Long> menuIds) {
        if (menuIds == null) {
            throw new BusinessException("菜单列表不能为空");
        }
        AdminAccount account = requireAccount(adminId);
        if (Boolean.TRUE.equals(account.getIsSuper())) {
            throw new BusinessException("超级管理员拥有全部菜单，无需授权");
        }

        List<AdminMenu> menus = menuIds.isEmpty()
                ? List.of()
                : menuRepository.findByIdIn(menuIds);
        for (AdminMenu menu : menus) {
            if (Boolean.TRUE.equals(menu.getSuperOnly())) {
                throw new BusinessException("菜单「" + menu.getMenuName() + "」仅超管可用");
            }
        }

        accountMenuRepository.deleteByAdminUserId(adminId);
        List<AdminAccountMenu> rows = menus.stream().map(menu -> {
            AdminAccountMenu row = new AdminAccountMenu();
            row.setAdminUserId(adminId);
            row.setMenuId(menu.getId());
            return row;
        }).toList();
        accountMenuRepository.saveAll(rows);
    }

    private AdminView toView(AdminAccount account, User user) {
        boolean superAdmin = Boolean.TRUE.equals(account.getIsSuper());
        int menuCount = superAdmin
                ? (int) menuRepository.count()
                : accountMenuRepository.findByAdminUserId(account.getId()).size();
        return new AdminView(account.getId(), account.getUserId(),
                user == null ? "未知用户" : user.getUsername(),
                user == null ? "未知用户" : user.getDisplayName(),
                superAdmin, account.getStatus(), account.getRemark(),
                account.getCreatedAt(), menuCount);
    }

    private AdminAccount requireAccount(Long adminId) {
        return accountRepository.findById(adminId)
                .orElseThrow(() -> new BusinessException("管理员不存在"));
    }

    private Long currentAdminId(String username) {
        return userRepository.findByUsername(username)
                .flatMap(user -> accountRepository.findByUserId(user.getId()))
                .map(AdminAccount::getId)
                .orElse(null);
    }

    private boolean isSelf(String operator, AdminAccount account) {
        Optional<User> user = userRepository.findByUsername(operator);
        return user.isPresent() && user.get().getId().equals(account.getUserId());
    }

    /**
     * 系统至少保留一个启用的超级管理员
     */
    private void ensureSuperAdminRemains() {
        long remaining = accountRepository.countByIsSuperAndStatus(true, 1);
        if (remaining <= 1) {
            throw new BusinessException("系统至少保留一个启用的超级管理员");
        }
    }
}
