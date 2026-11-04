package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.common.result.R;
import com.im.pivot.client.AuthClient;
import com.im.pivot.entity.User;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.ForbiddenException;
import com.im.pivot.handler.GlobalExceptionHandler.UnauthorizedException;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.util.Gender;
import com.im.pivot.util.NicknameRules;
import com.im.pivot.util.TokenCookieUtil;
import com.im.pivot.util.UserTitle;
import com.im.pivot.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 管理员用户服务
 */
@Service
@RequiredArgsConstructor
public class AdminUserServiceImpl implements AdminUserService {
    private final UserRepository userRepository;
    private final AuthClient authClient;
    private final OnlineUserService onlineUserService;
    private final IpRegionService ipRegionService;
    private final EimTokenService eimTokenService;
    private final NicknameService nicknameService;
    private final TokenCookieUtil tokenCookieUtil;

    @Value("${auth.internal-secret}")
    private String internalSecret;

    BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /** 超级管理员登录。 */
    @Override
    public Map<String, String> adminLogin(String username, String password) {
        Optional<User> userOptional = userRepository.findByUsername(username);
        if (userOptional.isPresent()) {
            User user = userOptional.get();
            /**
             * 验证密码和超级管理员权限
             */
            if (passwordEncoder.matches(password, user.getPassword())
                    && Boolean.TRUE.equals(user.getIsSuperAdmin())) {

                /**
                 * 通过 Feign 调用 im-auth 生成 token
                 */
                Map<String, String> authRequest = new HashMap<>();
                authRequest.put("username", username);
                R<Map<String, String>> loginResult = authClient.login(authRequest, internalSecret);
                Map<String, String> tokens = loginResult != null ? loginResult.getData() : null;
                if (tokens == null) return null;

                /**
                 * 存储最新 token 对，供刷新时比对（管理员登出后失效）
                 */
                eimTokenService.storeTokens(username, tokens.get("accessToken"), tokens.get("refreshToken"));
                return tokens;
            }
        }
        return null;
    }

    /** 检查是否为超级管理员。 */
    @Override
    public boolean isSuperAdmin(String username) {
        Optional<User> userOptional = userRepository.findByUsername(username);
        return userOptional.isPresent()
                && Boolean.TRUE.equals(userOptional.get().getIsSuperAdmin());
    }

    /** 管理员登录并签发令牌。 */
    @Override
    public Map<String, Object> login(User user,
                                     HttpServletRequest request,
                                     HttpServletResponse response) {
        Map<String, String> tokens = adminLogin(user.getUsername(), user.getPassword());
        if (tokens == null) {
            throw new UnauthorizedException("控制台登录失败");
        }
        /**
         * refreshToken 不下发到响应体，改存 HttpOnly Cookie（XSS 不可读）
         */
        tokenCookieUtil.setRefreshTokenCookie(response, request, tokens.get("refreshToken"));
        Map<String, Object> responseBody = new HashMap<>();
        responseBody.put("message", "控制台登录成功");
        responseBody.put("accessToken", tokens.get("accessToken"));
        return responseBody;
    }

    /** 管理端：获取所有用户信息（含权限校验）。 */
    @Override
    public List<Map<String, Object>> listUsersForAdmin(String operator) {
        requireSuperAdmin(operator);
        return getAllUsers();
    }

    /** 管理端：添加新员工。 */
    @Override
    public Map<String, Object> addEmployeeForAdmin(String operator, User newUser) {
        requireSuperAdmin(operator);
        try {
            User savedUser = addEmployee(newUser);
            Map<String, Object> response = new HashMap<>();
            response.put("message", "用户添加成功");
            response.put("user", savedUser);
            return response;
        } catch (Exception e) {
            throw new BusinessException(e.getMessage());
        }
    }

    /** 管理端：删除员工。 */
    @Override
    public Map<String, Object> deleteEmployeeForAdmin(String operator, Long userId) {
        requireSuperAdmin(operator);
        try {
            deleteEmployee(userId);
            Map<String, Object> response = new HashMap<>();
            response.put("message", "用户删除成功");
            return response;
        } catch (Exception e) {
            throw new BusinessException(e.getMessage());
        }
    }

    /** 管理端：修改员工信息。 */
    @Override
    public Map<String, Object> updateEmployeeForAdmin(String operator, Long userId,
                                                      Map<String, Object> updates) {
        requireSuperAdmin(operator);
        try {
            User updatedUser = updateEmployee(userId, updates);
            Map<String, Object> response = new HashMap<>();
            response.put("message", "用户信息更新成功");
            response.put("user", updatedUser);
            return response;
        } catch (Exception e) {
            throw new BusinessException(e.getMessage());
        }
    }

    /** 管理端：设置/取消超级管理员权限。 */
    @Override
    public Map<String, Object> setAdminStatusForAdmin(String operator, Long userId, Boolean isSuperAdmin) {
        requireSuperAdmin(operator);
        try {
            User updatedUser = setAdminStatus(userId, isSuperAdmin);
            Map<String, Object> response = new HashMap<>();
            response.put("message", "超级管理员权限更新成功");
            response.put("user", updatedUser);
            return response;
        } catch (Exception e) {
            throw new BusinessException(e.getMessage());
        }
    }

    /** 管理端：控制台统计数据。 */
    @Override
    public Map<String, Object> dashboardForAdmin(String operator) {
        requireSuperAdmin(operator);
        return getDashboardData();
    }

    /**
     * 校验操作者必须具备超级管理员权限，否则抛出 403
     */
    private void requireSuperAdmin(String operator) {
        if (!isSuperAdmin(operator)) {
            throw new ForbiddenException("无权限访问");
        }
    }

    /** 获取所有用户信息（排除敏感字段）。 */
    @Override
    public List<Map<String, Object>> getAllUsers() {
        List<Map<String, Object>> result = new ArrayList<>();
        Pageable pageable = PageRequest.of(0, 500);
        Page<User> page;
        do {
            page = userRepository.findAll(pageable);
            for (User user : page.getContent()) {
                result.add(toUserMap(user));
            }
            pageable = pageable.next();
        } while (page.hasNext());
        return result;
    }

    /**
     * 用户实体转管理端展示用的 Map（排除敏感字段）
     */
    private Map<String, Object> toUserMap(User user) {
        Map<String, Object> userMap = new HashMap<>();
        userMap.put("id", user.getId());
        userMap.put("username", user.getUsername());
        userMap.put("nickname", user.getDisplayName());
        userMap.put("isSuperAdmin", user.getIsSuperAdmin());
        userMap.put("isOnline", onlineUserService.isUserOnline(user.getUsername()));
        userMap.put("age", user.getAge());
        userMap.put("region", user.getRegion());
        userMap.put("bio", user.getBio());
        userMap.put("joinDate", user.getJoinDate());
        userMap.put("gender", user.getGender());
        userMap.put("level", user.getLevel());
        userMap.put("title", user.getTitle());
        userMap.put("titleName", user.getTitle() != null ? user.getTitle().getDisplayName() : UserTitle.fromLevel(user.getLevel() == null ? 1 : user.getLevel()).getDisplayName());
        userMap.put("titleColor", user.getTitle() != null ? user.getTitle().getColor() : UserTitle.fromLevel(user.getLevel() == null ? 1 : user.getLevel()).getColor());
        userMap.put("phone", user.getPhone());
        userMap.put("email", user.getEmail());
        /**
         * IP 属地（最近登录时记录在 Redis）
         */
        userMap.put("ipRegion", ipRegionService.getByUsername(user.getUsername()));
        return userMap;
    }

    /** 添加新用户。 */
    @Override
    public User addEmployee(User newUser) {
        if (userRepository.existsByUsername(newUser.getUsername())) {
            throw new IllegalArgumentException("用户名已存在");
        }
        newUser.setIsSuperAdmin(null);
        /**
         * 后台建号同样默认昵称跟随账户号
         */
        newUser.setNickname(NicknameRules.normalizeOrDefault(newUser.getNickname(), newUser.getUsername()));
        newUser.setPassword(passwordEncoder.encode(newUser.getPassword()));

        User saved = userRepository.save(newUser);
        nicknameService.put(saved.getUsername(), saved.getDisplayName());
        return saved;
    }

    /** 删除用户。 */
    @Override
    public void deleteEmployee(Long userId) {
        Optional<User> userOptional = userRepository.findById(userId);
        if (userOptional.isPresent()) {
            User user = userOptional.get();
            /**
             * 检查是否是最后一个超级管理员
             */
            if (Boolean.TRUE.equals(user.getIsSuperAdmin())) {
                long superAdminCount = userRepository.countByIsSuperAdmin(true);
                if (superAdminCount <= 1) {
                    throw new IllegalArgumentException("系统中必须至少保留一个超级管理员");
                }
            }
            /**
             * 不能删除超级管理员
             */
            if (Boolean.TRUE.equals(user.getIsSuperAdmin())) {
                throw new IllegalArgumentException("不能删除超级管理员");
            }

            userRepository.delete(user);
        } else {
            throw new IllegalArgumentException("用户不存在");
        }
    }

    /** 修改用户信息。 */
    @Override
    public User updateEmployee(Long userId, Map<String, Object> updates) {
        Optional<User> userOptional = userRepository.findById(userId);
        if (!userOptional.isPresent()) {
            throw new IllegalArgumentException("用户不存在");
        }

        User user = userOptional.get();

        /**
         * 更新允许修改的字段
         */
        if (updates.containsKey("age")) {
            user.setAge((Integer) updates.get("age"));
        }
        if (updates.containsKey("region")) {
            user.setRegion((String) updates.get("region"));
        }
        if (updates.containsKey("bio")) {
            user.setBio((String) updates.get("bio"));
        }
        if (updates.containsKey("gender")) {
            user.setGender(Gender.valueOf((String) updates.get("gender")));
        }
        if (updates.containsKey("phone")) {
            user.setPhone((String) updates.get("phone"));
        }
        if (updates.containsKey("email")) {
            user.setEmail((String) updates.get("email"));
        }
        /**
         * 昵称允许后台修正；账户号 username 自始至终不开放修改
         */
        if (updates.containsKey("nickname")) {
            Object raw = updates.get("nickname");
            user.setNickname(NicknameRules.normalize(raw == null ? null : String.valueOf(raw)));
        }

        /**
         * 如果有密码更新，则加密存储
         */
        if (updates.containsKey("password")) {
            String newPassword = (String) updates.get("password");
            if (newPassword != null && !newPassword.isEmpty()) {
                user.setPassword(passwordEncoder.encode(newPassword));
            }
        }

        User saved = userRepository.save(user);
        nicknameService.invalidate(saved.getUsername(), saved.getId());
        return saved;
    }
    /** 设置/取消超级管理员权限。 */
    @Override
    public User setAdminStatus(Long userId, Boolean isSuperAdmin) {
        Optional<User> userOptional = userRepository.findById(userId);
        if (!userOptional.isPresent()) {
            throw new IllegalArgumentException("用户不存在");
        }

        User user = userOptional.get();

        /**
         * 检查是否是取消最后一个超级管理员
         */
        if (Boolean.TRUE.equals(user.getIsSuperAdmin()) && !isSuperAdmin) {
            long superAdminCount = userRepository.countByIsSuperAdmin(true);
            if (superAdminCount <= 1) {
                throw new IllegalArgumentException("系统中必须至少保留一个超级管理员");
            }
        }

        user.setIsSuperAdmin(isSuperAdmin);
        return userRepository.save(user);
    }
    /** 汇总控制台统计数据（用户量/在线/年龄/性别/地区/注册时间分布）。 */
    @Override
    public Map<String, Object> getDashboardData() {
        Map<String, Object> data = new HashMap<>();

        /**
         * 1. 已注册用户数量
         */
        long totalUsers = userRepository.count();
        data.put("totalUsers", totalUsers);

        /**
         * 2. 在线用户数量（从Redis获取，毫秒级响应）
         */
        long onlineUsers = SessionRegistry.get().onlineUserCount();
        data.put("onlineUsers", onlineUsers);

        /**
         * 3. 年龄分布
         */
        List<Object[]> ageDistribution = userRepository.getAgeDistribution();
        Map<String, Long> ageGroups = new LinkedHashMap<>();
        ageGroups.put("18-25", 0L);
        ageGroups.put("26-35", 0L);
        ageGroups.put("36-45", 0L);
        ageGroups.put("46+", 0L);

        for (Object[] row : ageDistribution) {
            Integer age = (Integer) row[0];
            Long count = (Long) row[1];

            if (age != null) {
                if (age >= 18 && age <= 25) {
                    ageGroups.put("18-25", ageGroups.get("18-25") + count);
                } else if (age >= 26 && age <= 35) {
                    ageGroups.put("26-35", ageGroups.get("26-35") + count);
                } else if (age >= 36 && age <= 45) {
                    ageGroups.put("36-45", ageGroups.get("36-45") + count);
                } else if (age > 45) {
                    ageGroups.put("46+", ageGroups.get("46+") + count);
                }
            }
        }
        data.put("ageDistribution", ageGroups);

        /**
         * 4. 性别分布
         */
        List<Object[]> genderCounts = userRepository.countUsersByGender();
        Map<String, Long> genderDistribution = genderCounts.stream()
                .collect(Collectors.toMap(
                        arr -> ((Gender) arr[0]).name(),
                        arr -> (Long) arr[1]
                ));
        data.put("genderDistribution", genderDistribution);

        /**
         * 5. 地区分布
         */
        List<Object[]> regionCounts = userRepository.countUsersByRegion();
        Map<String, Long> regionDistribution = regionCounts.stream()
                .collect(Collectors.toMap(
                        arr -> (String) arr[0],
                        arr -> (Long) arr[1]
                ));
        data.put("regionDistribution", regionDistribution);

        /**
         * 6. 注册时间分布
         */
        List<Object[]> joinDateCounts = userRepository.countUsersByJoinDate();
        Map<String, Long> joinDateDistribution = joinDateCounts.stream()
                .collect(Collectors.toMap(
                        arr -> arr[0].toString(), /** 日期字符串 */
                        arr -> (Long) arr[1]
                ));
        data.put("joinDateDistribution", joinDateDistribution);

        return data;
    }
}