package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.client.AuthClient;
import com.im.pivot.dto.AdminLoginRequest;
import com.im.pivot.entity.AdminAccount;
import com.im.pivot.entity.User;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.ForbiddenException;
import com.im.pivot.handler.GlobalExceptionHandler.UnauthorizedException;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.util.Gender;
import com.im.pivot.util.NicknameRules;
import com.im.pivot.util.TokenCookieUtil;
import com.im.pivot.util.UserTitle;
import com.im.pivot.repository.AdminAccountMenuRepository;
import com.im.pivot.repository.AdminAccountRepository;
import com.im.pivot.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 管理员用户服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminUserServiceImpl implements AdminUserService {
    /** 管理端列表单页上限：防止一次拉全表 */
    private static final int MAX_PAGE_SIZE = 100;

    /** 仪表盘聚合缓存有效期（秒）：30 秒内重复刷新直接复用，避免每次 count + 4 个 GROUP BY */
    private static final long DASHBOARD_CACHE_SECONDS = 30;
    private static final String DASHBOARD_CACHE_KEY = "dashboard";

    /**
     * 仪表盘 DB 统计缓存（只缓存聚合结果，在线人数每次实时读取）。
     * 管理端写操作后主动失效，保证后台自洽。
     */
    private final Cache<String, Map<String, Object>> dashboardCache = Caffeine.newBuilder()
            .maximumSize(1)
            .expireAfterWrite(DASHBOARD_CACHE_SECONDS, TimeUnit.SECONDS)
            .build();

    private final UserRepository userRepository;
    private final AdminAccountRepository adminAccountRepository;
    private final AdminAccountMenuRepository adminAccountMenuRepository;
    private final AuthClient authClient;
    private final OnlineUserService onlineUserService;
    private final IpRegionService ipRegionService;
    private final EimTokenService eimTokenService;
    private final NicknameService nicknameService;
    private final TokenCookieUtil tokenCookieUtil;

    /** 用字段注入，避免改变既有测试里的全参构造调用 */
    @Autowired
    private CaptchaService captchaService;

    @Value("${auth.internal-secret}")
    private String internalSecret;

    /**
     * BCrypt 成本因子
     */
    BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder(8);

    /** 管理员登录：校验密码与控制台管理员身份，不要求超管。 */
    @Override
    public Map<String, String> adminLogin(String username, String password) {
        Optional<User> userOptional = userRepository.findByUsername(username);
        if (userOptional.isPresent()) {
            User user = userOptional.get();
            /**
             * 密码正确且存在启用的管理员身份即可登录，菜单由授权决定
             */
            boolean adminEnabled = adminAccountRepository.findByUserId(user.getId())
                    .map(AdminAccount::isEnabled)
                    .orElse(false);
            if (passwordEncoder.matches(password, user.getPassword()) && adminEnabled) {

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

    /** 管理员登录并签发令牌。 */
    @Override
    public Map<String, Object> login(AdminLoginRequest loginRequest,
                                     HttpServletRequest request,
                                     HttpServletResponse response) {
        captchaService.validate(loginRequest.getCaptchaId(), loginRequest.getCaptchaCode());
        Map<String, String> tokens = adminLogin(loginRequest.getUsername(), loginRequest.getPassword());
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

    /** 管理端：服务端分页获取用户信息（在线状态/属地批量预取）。 */
    @Override
    public PageResult<Map<String, Object>> listUsersForAdmin(String operator, int page, int size,
                                                             String keyword, String sortField,
                                                             String sortDirection) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        String safeKeyword = keyword == null ? null : keyword.trim();
        if (safeKeyword != null && safeKeyword.isEmpty()) {
            safeKeyword = null;
        }

        PageRequest pageable = PageRequest.of(safePage - 1, safeSize, resolveSort(sortField, sortDirection));
        Page<User> userPage = safeKeyword == null
                ? userRepository.findAll(pageable)
                : userRepository.searchUsersByKeyword(safeKeyword, pageable);

        return new PageResult<>(buildUserMaps(userPage.getContent()), userPage.getTotalElements(),
                safePage, safeSize, userPage.getTotalPages());
    }

    /** 管理端：添加新员工。 */
    @Override
    public Map<String, Object> addEmployeeForAdmin(String operator, User newUser) {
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

    /** 管理端：控制台统计数据。 */
    @Override
    public Map<String, Object> dashboardForAdmin(String operator) {
        return getDashboardData();
    }

    /**
     * 本页用户转展示 Map：在线状态与 IP 属地各一次批量 Redis 读取
     */
    private List<Map<String, Object>> buildUserMaps(List<User> users) {
        if (users.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> usernames = users.stream().map(User::getUsername).collect(Collectors.toList());
        Map<String, Boolean> onlineCache = onlineUserService.batchCheckOnline(usernames);
        Map<String, String> regionCache = ipRegionService.batchGetByUsernames(usernames);

        List<Map<String, Object>> result = new ArrayList<>(users.size());
        for (User user : users) {
            result.add(toUserMap(user,
                    Boolean.TRUE.equals(onlineCache.get(user.getUsername())),
                    regionCache.get(user.getUsername())));
        }
        return result;
    }

    /**
     * 排序字段白名单：非法字段名会直接打穿分页查询，这里统一收敛到固定字段
     */
    private Sort resolveSort(String sortField, String sortDirection) {
        String field;
        switch (sortField == null ? "" : sortField) {
            case "username":
            case "nickname":
                // 前端列头叫「用户」，实际展示的是昵称：两种入参都归一到 nickname
                field = "nickname";
                break;
            case "level":
                field = "level";
                break;
            case "joinDate":
                field = "joinDate";
                break;
            default:
                field = "id";
        }
        Sort.Direction direction = "desc".equalsIgnoreCase(sortDirection)
                ? Sort.Direction.DESC : Sort.Direction.ASC;
        if ("id".equals(field)) {
            return Sort.by(direction, "id");
        }
        /**
         * 追加 id 兜底，避免非唯一字段排序时同值记录跨页漂移
         */
        return Sort.by(direction, field).and(Sort.by(Sort.Direction.ASC, "id"));
    }

    /**
     * 用户实体转管理端展示用的 Map（排除敏感字段）
     */
    private Map<String, Object> toUserMap(User user, boolean isOnline, String ipRegion) {
        Map<String, Object> userMap = new HashMap<>();
        userMap.put("id", user.getId());
        userMap.put("username", user.getUsername());
        userMap.put("nickname", user.getDisplayName());
        userMap.put("isOnline", isOnline);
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
         * IP 属地（最近登录时记录在 Redis，与在线状态一起批量预取）
         */
        userMap.put("ipRegion", ipRegion);
        return userMap;
    }

    /** 添加新用户。 */
    @Override
    public User addEmployee(User newUser) {
        if (userRepository.existsByUsername(newUser.getUsername())) {
            throw new IllegalArgumentException("用户名已存在");
        }
        /**
         * 后台建号同样默认昵称跟随账户号
         */
        newUser.setNickname(NicknameRules.normalizeOrDefault(newUser.getNickname(), newUser.getUsername()));
        newUser.setPassword(passwordEncoder.encode(newUser.getPassword()));

        User saved = userRepository.save(newUser);
        nicknameService.put(saved.getUsername(), saved.getDisplayName());
        // 用户总量/分布已变化，主动失效仪表盘聚合缓存
        dashboardCache.invalidateAll();
        return saved;
    }

    /** 删除用户，同时移除其管理员身份与授权记录。 */
    @Override
    public void deleteEmployee(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("用户不存在"));

        /**
         * 系统至少保留一个启用的超级管理员
         */
        adminAccountRepository.findByUserId(userId).ifPresent(account -> {
            if (Boolean.TRUE.equals(account.getIsSuper()) && account.isEnabled()) {
                long remaining = adminAccountRepository.countByIsSuperAndStatus(true, 1);
                if (remaining <= 1) {
                    throw new IllegalArgumentException("系统中必须至少保留一个超级管理员");
                }
            }
            adminAccountMenuRepository.deleteByAdminUserId(account.getId());
            adminAccountRepository.delete(account);
        });

        userRepository.delete(user);
        // 用户总量/分布已变化，主动失效仪表盘聚合缓存
        dashboardCache.invalidateAll();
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
        // 年龄/性别/地区等分布可能已变化，主动失效仪表盘聚合缓存
        dashboardCache.invalidateAll();
        return saved;
    }
    /** 汇总控制台统计数据（用户量/在线/年龄/性别/地区/注册时间分布）。 */
    @Override
    public Map<String, Object> getDashboardData() {
        Map<String, Object> snapshot;
        try {
            /**
             * 30 秒内复用聚合结果；加载失败时降级为直查，接口不返回 null
             */
            snapshot = dashboardCache.get(DASHBOARD_CACHE_KEY, key -> loadDashboardStatistics());
        } catch (Exception e) {
            log.warn("仪表盘聚合缓存加载失败，降级直查: {}", e.getMessage());
            snapshot = loadDashboardStatistics();
        }

        Map<String, Object> data = new HashMap<>(snapshot);

        /**
         * 在线人数不缓存：每次从 SessionRegistry 实时读取
         */
        data.put("onlineUsers", (long) SessionRegistry.get().onlineUserCount());
        return data;
    }

    /** 加载仪表盘 DB 聚合结果（不含在线人数，在线人数每次实时读取）。 */
    private Map<String, Object> loadDashboardStatistics() {
        Map<String, Object> data = new HashMap<>();

        /**
         * 1. 已注册用户数量
         */
        long totalUsers = userRepository.count();
        data.put("totalUsers", totalUsers);

        /**
         * 2. 年龄分布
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
         * 3. 性别分布
         */
        List<Object[]> genderCounts = userRepository.countUsersByGender();
        Map<String, Long> genderDistribution = genderCounts.stream()
                .collect(Collectors.toMap(
                        arr -> ((Gender) arr[0]).name(),
                        arr -> (Long) arr[1]
                ));
        data.put("genderDistribution", genderDistribution);

        /**
         * 4. 地区分布
         */
        List<Object[]> regionCounts = userRepository.countUsersByRegion();
        Map<String, Long> regionDistribution = regionCounts.stream()
                .collect(Collectors.toMap(
                        arr -> (String) arr[0],
                        arr -> (Long) arr[1]
                ));
        data.put("regionDistribution", regionDistribution);

        /**
         * 5. 注册时间分布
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