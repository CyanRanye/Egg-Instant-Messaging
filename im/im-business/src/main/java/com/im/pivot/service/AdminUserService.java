package com.im.pivot.service;

import com.im.common.result.R;
import com.im.pivot.client.AuthClient;
import com.im.pivot.entity.User;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.util.Gender;
import com.im.pivot.util.NicknameRules;
import com.im.pivot.util.UserTitle;
import com.im.pivot.repository.UserRepository;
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
public class AdminUserService {
    private final UserRepository userRepository;
    private final AuthClient authClient;
    private final OnlineUserService onlineUserService;
    private final IpRegionService ipRegionService;
    private final EimTokenService eimTokenService;
    private final NicknameService nicknameService;

    @Value("${auth.internal-secret}")
    private String internalSecret;

    BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    // 超级管理员登录
    public Map<String, String> adminLogin(String username, String password) {
        Optional<User> userOptional = userRepository.findByUsername(username);
        if (userOptional.isPresent()) {
            User user = userOptional.get();
            // 验证密码和超级管理员权限
            if (passwordEncoder.matches(password, user.getPassword())
                    && Boolean.TRUE.equals(user.getIsSuperAdmin())) {

                // 通过 Feign 调用 im-auth 生成 token
                Map<String, String> authRequest = new HashMap<>();
                authRequest.put("username", username);
                R<Map<String, String>> loginResult = authClient.login(authRequest, internalSecret);
                Map<String, String> tokens = loginResult != null ? loginResult.getData() : null;
                if (tokens == null) return null;

                // 存储最新 token 对，供刷新时比对（管理员登出后失效）
                eimTokenService.storeTokens(username, tokens.get("accessToken"), tokens.get("refreshToken"));
                return tokens;
            }
        }
        return null;
    }

    // 检查是否为超级管理员
    public boolean isSuperAdmin(String username) {
        Optional<User> userOptional = userRepository.findByUsername(username);
        return userOptional.isPresent()
                && Boolean.TRUE.equals(userOptional.get().getIsSuperAdmin());
    }

    // 获取所有用户信息（排除敏感字段）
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
        // IP 属地（最近登录时记录在 Redis）
        userMap.put("ipRegion", ipRegionService.getByUsername(user.getUsername()));
        return userMap;
    }

    // 添加新用户
    public User addEmployee(User newUser) {
        if (userRepository.existsByUsername(newUser.getUsername())) {
            throw new IllegalArgumentException("用户名已存在");
        }
        newUser.setIsSuperAdmin(null);
        // 后台建号同样默认昵称跟随账户号
        newUser.setNickname(NicknameRules.normalizeOrDefault(newUser.getNickname(), newUser.getUsername()));
        newUser.setPassword(passwordEncoder.encode(newUser.getPassword()));

        User saved = userRepository.save(newUser);
        nicknameService.put(saved.getUsername(), saved.getDisplayName());
        return saved;
    }

    // 删除用户
    public void deleteEmployee(Long userId) {
        Optional<User> userOptional = userRepository.findById(userId);
        if (userOptional.isPresent()) {
            User user = userOptional.get();
            // 检查是否是最后一个超级管理员
            if (Boolean.TRUE.equals(user.getIsSuperAdmin())) {
                long superAdminCount = userRepository.countByIsSuperAdmin(true);
                if (superAdminCount <= 1) {
                    throw new IllegalArgumentException("系统中必须至少保留一个超级管理员");
                }
            }
            // 不能删除超级管理员
            if (Boolean.TRUE.equals(user.getIsSuperAdmin())) {
                throw new IllegalArgumentException("不能删除超级管理员");
            }

            userRepository.delete(user);
        } else {
            throw new IllegalArgumentException("用户不存在");
        }
    }


    // 更新用户信息
    public User updateEmployee(Long userId, Map<String, Object> updates) {
        Optional<User> userOptional = userRepository.findById(userId);
        if (!userOptional.isPresent()) {
            throw new IllegalArgumentException("用户不存在");
        }

        User user = userOptional.get();

        // 更新允许修改的字段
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
        // 昵称允许后台修正；账户号 username 自始至终不开放修改
        if (updates.containsKey("nickname")) {
            Object raw = updates.get("nickname");
            user.setNickname(NicknameRules.normalize(raw == null ? null : String.valueOf(raw)));
        }

        // 如果有密码更新，则加密存储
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
    // 设置/取消超级管理员权限
    public User setAdminStatus(Long userId, Boolean isSuperAdmin) {
        Optional<User> userOptional = userRepository.findById(userId);
        if (!userOptional.isPresent()) {
            throw new IllegalArgumentException("用户不存在");
        }

        User user = userOptional.get();

        // 检查是否是取消最后一个超级管理员
        if (Boolean.TRUE.equals(user.getIsSuperAdmin()) && !isSuperAdmin) {
            long superAdminCount = userRepository.countByIsSuperAdmin(true);
            if (superAdminCount <= 1) {
                throw new IllegalArgumentException("系统中必须至少保留一个超级管理员");
            }
        }

        user.setIsSuperAdmin(isSuperAdmin);
        return userRepository.save(user);
    }
    public Map<String, Object> getDashboardData() {
        Map<String, Object> data = new HashMap<>();

        // 1. 已注册用户数量
        long totalUsers = userRepository.count();
        data.put("totalUsers", totalUsers);

        // 2. 在线用户数量（从Redis获取，毫秒级响应）
        long onlineUsers = SessionRegistry.get().onlineUserCount();
        data.put("onlineUsers", onlineUsers);

        // 3. 年龄分布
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

        // 4. 性别分布
        List<Object[]> genderCounts = userRepository.countUsersByGender();
        Map<String, Long> genderDistribution = genderCounts.stream()
                .collect(Collectors.toMap(
                        arr -> ((Gender) arr[0]).name(),
                        arr -> (Long) arr[1]
                ));
        data.put("genderDistribution", genderDistribution);

        // 5. 地区分布
        List<Object[]> regionCounts = userRepository.countUsersByRegion();
        Map<String, Long> regionDistribution = regionCounts.stream()
                .collect(Collectors.toMap(
                        arr -> (String) arr[0],
                        arr -> (Long) arr[1]
                ));
        data.put("regionDistribution", regionDistribution);

        // 6. 注册时间分布
        List<Object[]> joinDateCounts = userRepository.countUsersByJoinDate();
        Map<String, Long> joinDateDistribution = joinDateCounts.stream()
                .collect(Collectors.toMap(
                        arr -> arr[0].toString(), // 日期字符串
                        arr -> (Long) arr[1]
                ));
        data.put("joinDateDistribution", joinDateDistribution);

        return data;
    }
}