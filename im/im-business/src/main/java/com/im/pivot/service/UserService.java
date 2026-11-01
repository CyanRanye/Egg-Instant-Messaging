package com.im.pivot.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.common.result.R;
import com.im.pivot.client.AuthClient;
import com.im.pivot.dto.BanCheckRequest;
import com.im.pivot.dto.LoginRequest;
import com.im.pivot.entity.User;
import com.im.pivot.handler.GlobalExceptionHandler.AccountLockedException;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.NotFoundException;
import com.im.pivot.handler.GlobalExceptionHandler.ServerErrorException;
import com.im.pivot.handler.GlobalExceptionHandler.UnauthorizedException;
import com.im.pivot.Listener.UserEntityListener;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.util.NicknameRules;
import com.im.pivot.util.TokenCookieUtil;
import com.im.pivot.util.UserTitle;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 用户服务类
 */
@Service
@RequiredArgsConstructor
public class UserService {
    private final UserRepository userRepository;
    private final UserContactRepository userContactRepository;
    private final AuthClient authClient;
    private final OnlineUserService onlineUserService;
    private final EimTokenService eimTokenService;
    private final NicknameService nicknameService;
    private final RedisTemplate<String, Object> redisTemplate;
    private final HeartbeatService heartbeatService;
    private final DndService dndService;
    private final IpRegionService ipRegionService;
    private final TokenCookieUtil tokenCookieUtil;

    /**
     * 登录失败锁定相关常量
     */
    private static final String LOGIN_FAIL_PREFIX = "login:fail:";
    private static final long LOGIN_FAIL_TTL_MINUTES = 10;
    private static final int MAX_LOGIN_FAIL_COUNT = 5;

    @Value("${auth.internal-secret}")
    private String internalSecret;

    public BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /**
     * 注册新用户
     * 当users表没有任何账号数据时，默认该用户为超级管理员
     */
    public User registerUser(User user) {
        if (userRepository.existsByUsername(user.getUsername())) {
            throw new IllegalArgumentException("账户号已存在");
        }
        /**
         * 注册成功后昵称自动跟随账户号；前端若同时提交了昵称则沿用（支持中文/emoji，按 36 个字符截断）
         */
        user.setNickname(NicknameRules.normalizeOrDefault(user.getNickname(), user.getUsername()));
        String encodedPassword = passwordEncoder.encode(user.getPassword());
        user.setPassword(encodedPassword);
        if (userRepository.count() == 0) {
            user.setIsSuperAdmin(true);
        }
        User saved = userRepository.save(user);
        nicknameService.put(saved.getUsername(), saved.getDisplayName());
        return saved;
    }

    /**
     * 检查用户是否已登录（基于Redis）
     */
    public Map<String, Object> checkLoginStatus(String username) {
        Map<String, Object> result = new HashMap<>();
        boolean alreadyLoggedIn = onlineUserService.isUserOnline(username);
        result.put("alreadyLoggedIn", alreadyLoggedIn);
        if (alreadyLoggedIn) {
            result.put("deviceId", onlineUserService.getDeviceId(username));
        }
        return result;
    }

    /**
     * 强制登录（基于Redis）
     */
    public void forceLogin(String username, String newDeviceId) {
        Optional<User> userOptional = userRepository.findByUsername(username);
        userOptional.ifPresent(user -> {
            /**
             * 写入Redis（自动处理顶号检测）
             */
            onlineUserService.userOnline(username, newDeviceId);
        });
    }

    /**
     * 账号密码登录（基于Redis）
     * 支持用户名和邮箱两种方式登录
     * 密码错误次数 >= 5 时锁定账号（Redis KV，TTL 10分钟）
     */
    public Map<String, String> loginUser(String credential, String password, String deviceId) {
        Optional<User> userOptional = userRepository.findByUsername(credential);
        if (userOptional.isEmpty()) {
            userOptional = userRepository.findByEmail(credential);
        }
        if (userOptional.isEmpty()) {
            return null;
        }
        User user = userOptional.get();
        String username = user.getUsername();

        /**
         * 账号已被锁定（失败次数达5次），任何登录尝试直接拒绝
         */
        if (isLoginLocked(username)) {
            throw new AccountLockedException("密码错误次数过多，账号已锁定，请在 " + LOGIN_FAIL_TTL_MINUTES + " 分钟后重试");
        }

        if (passwordEncoder.matches(password, user.getPassword())) {
            /**
             * 登录成功，清除登录失败计数
             */
            clearLoginFailCount(username);
            /**
             * 登录时刷新等级与头衔(等级由注册时间推算,老数据可能过期)
             */
            if (refreshLevelAndTitle(user)) {
                userRepository.save(user);
            }
            /**
             * 写入Redis（自动处理顶号检测，无需写DB）
             */
            onlineUserService.userOnline(username, deviceId);

            /**
             * 通过 Feign 调用 im-auth 生成 token
             */
            Map<String, String> authRequest = new HashMap<>();
            authRequest.put("username", username);
            R<Map<String, String>> loginResult = authClient.login(authRequest, internalSecret);
            Map<String, String> tokens = loginResult != null ? loginResult.getData() : null;
            if (tokens == null) return null;

            /**
             * 存储最新 token 对，供刷新时比对（登出/被踢后失效）
             */
            eimTokenService.storeTokens(username, tokens.get("accessToken"), tokens.get("refreshToken"));

            tokens.put("deviceId", deviceId);
            return tokens;
        }

        /**
         * 密码错误：失败计数 +1，达到5次时锁定账号
         */
        int failCount = incrementLoginFailCount(username);
        if (failCount >= MAX_LOGIN_FAIL_COUNT) {
            throw new AccountLockedException("密码错误次数过多，账号已锁定，请在 " + LOGIN_FAIL_TTL_MINUTES + " 分钟后重试");
        }
        return null;
    }

    /**
     * 是否已锁定（失败次数达到上限）
     * key 过期自动解锁
     */
    private boolean isLoginLocked(String username) {
        Object count = redisTemplate.opsForValue().get(loginFailKey(username));
        int failCount = count == null ? 0 : Integer.parseInt(count.toString());
        return failCount >= MAX_LOGIN_FAIL_COUNT;
    }

    /**
     * 登录失败计数 +1，并重置 TTL（当前时间 + 10分钟）
     */
    private int incrementLoginFailCount(String username) {
        String key = loginFailKey(username);
        Long count = redisTemplate.opsForValue().increment(key);
        int failCount = count == null ? 1 : count.intValue();
        redisTemplate.expire(key, LOGIN_FAIL_TTL_MINUTES, TimeUnit.MINUTES);
        return failCount;
    }

    /**
     * 登录成功时清除登录失败计数
     */
    private void clearLoginFailCount(String username) {
        redisTemplate.delete(loginFailKey(username));
    }

    /**
     * 构造登录失败计数 Redis 键
     */
    private String loginFailKey(String username) {
        return LOGIN_FAIL_PREFIX + username;
    }

    /**
     * 验证设备ID（基于Redis）
     */
    /**
     * 登出（基于Redis）
     *
     * <p><b>设备归属守卫</b>：会话记录（token 对）与在线标记都是账号维度的。
     * 被顶号的旧设备登出时，它的 deviceId 与当前权威设备不一致 —— 若不拦截，
     * {@code userOffline + invalidate} 会把新设备的在线标记和会话记录一并清掉，
     * 造成新设备 WebSocket 无限「会话已失效」、在线状态错乱。
     * 因此只有权威设备本人（或未携带 deviceId 的请求）才能终结账号会话。</p>
     */
    public void logoutUser(String username, String deviceId) {
        String currentDevice = onlineUserService.getDeviceId(username);
        boolean authoritative = deviceId == null || deviceId.isBlank()
                || deviceId.equals(currentDevice);
        if (!authoritative) {
            return;
        }
        onlineUserService.userOffline(username);
        /**
         * 登出后 token 立即失效，无法再续期
         */
        eimTokenService.invalidate(username);
    }

    /**
     * 检测用户是否在线（基于Redis）
     */
    public boolean isUserOnline(String username) {
        return onlineUserService.isUserOnline(username);
    }

    /**
     * 获取用户设备ID（基于Redis）
     */
    public String getDeviceId(String username) {return onlineUserService.getDeviceId(username);}

    /**
     * 登录时刷新等级与头衔
     * 仅在值真正变化时返回 true,由调用方决定是否落库,避免每次登录都产生一次 UPDATE。
     */
    public boolean refreshLevelAndTitle(User user) {
        Integer oldLevel = user.getLevel();
        UserTitle oldTitle = user.getTitle();
        UserEntityListener.applyLevelAndTitle(user);
        return !Objects.equals(oldLevel, user.getLevel()) || oldTitle != user.getTitle();
    }

    /**
     * 获取用户作品列表
     */
    public List<Map<String, String>> getWorksList(User user) {
        if (user.getWorks() == null || user.getWorks().isEmpty()) {
            return new ArrayList<>();
        }
        try {
            return OBJECT_MAPPER.readValue(user.getWorks(), new TypeReference<List<Map<String, String>>>() {});
        } catch (IOException e) {
            e.printStackTrace();
            return new ArrayList<>();
        }
    }

    /**
     * 写入用户作品列表 JSON
     */
    public void setWorksList(User user, List<Map<String, String>> worksList) {
        try {
            user.setWorks(OBJECT_MAPPER.writeValueAsString(worksList));
        } catch (IOException e) {
            e.printStackTrace();
            user.setWorks("[]");
        }
    }


    /**
     * 获取用户黑名单
     */
    public List<String> getBlacklist(User user) {
        if (user.getBlacklist() == null || user.getBlacklist().isEmpty()) {
            return new ArrayList<>();
        }
        try {
            return OBJECT_MAPPER.readValue(user.getBlacklist(), new TypeReference<List<String>>() {});
        } catch (IOException e) {
            e.printStackTrace();
            return new ArrayList<>();
        }
    }

    /**
     * 设置用户黑名单
     */
    public void setBlacklist(User user, List<String> blacklist) {
        try {
            user.setBlacklist(OBJECT_MAPPER.writeValueAsString(blacklist));
        } catch (IOException e) {
            e.printStackTrace();
            user.setBlacklist("[]");
        }
    }

    /**
     * 添加用户到黑名单
     */
    public void addToBlacklist(User user, String username) {
        List<String> currentBlacklist = getBlacklist(user);
        if (!currentBlacklist.contains(username)) {
            currentBlacklist.add(username);
            setBlacklist(user, currentBlacklist);
        }
    }

    /**
     * 从黑名单移除用户
     */
    public void removeFromBlacklist(User user, String username) {
        List<String> currentBlacklist = getBlacklist(user);
        currentBlacklist.remove(username);
        setBlacklist(user, currentBlacklist);
    }

    /**
     * 检查用户是否在黑名单中
     */
    public boolean isInBlacklist(User user, String username) {
        return getBlacklist(user).contains(username);
    }

    /**
     * 随机推荐用户列表
     * 每页固定20条，不足20条全量返回
     * 数据库分批拉取（每批200条），避免全量加载 OOM
     * 使用 SecureRandom 生成不可预测的种子，Random(seed) 保证同一轮翻页 shuffle 顺序一致、页间绝不重复
     * @param page            页码（从1开始）
     * @param currentUsername 当前用户名（排除自身）
     * @param seed            随机种子，首次为 null 时服务端生成，后续翻页回传相同 seed
     * @return Map 包含 "seed"（Long）和 "users"（List）
     */
    public Map<String, Object> recommendUsers(int page, String currentUsername, Long seed) {
        Map<String, Object> result = new HashMap<>();

        /**
         * 查询当前用户的好友用户名集合，用于排除已添加的好友
         */
        Set<String> friendUsernames = currentUsername != null
                ? new HashSet<>(userContactRepository.findContactUsernamesByUsername(currentUsername))
                : Collections.emptySet();

        /**
         * 分批拉取全量用户名（每批200条），只收集轻量字符串，避免 OOM
         */
        List<String> allUsernames = new ArrayList<>();
        Pageable pageable = PageRequest.of(0, 200);
        Page<User> userPage;
        do {
            userPage = userRepository.findAll(pageable);
            for (User user : userPage.getContent()) {
                if (currentUsername != null && !user.getUsername().equals(currentUsername)
                        && !friendUsernames.contains(user.getUsername())) {
                    allUsernames.add(user.getUsername());
                }
            }
            pageable = pageable.next();
        } while (userPage.hasNext());

        if (allUsernames.isEmpty()) {
            result.put("seed", seed);
            result.put("users", Collections.emptyList());
            return result;
        }

        /**
         * 首次请求生成不可预测的种子
         */
        if (seed == null) {
            seed = new SecureRandom().nextLong();
        }

        /**
         * 用种子创建确定性 Random，保证同一轮翻页 shuffle 顺序一致
         */
        List<String> shuffled = new ArrayList<>(allUsernames);
        Collections.shuffle(shuffled, new Random(seed));

        int pageSize = 20;
        int start = (page - 1) * pageSize;
        int end = Math.min(start + pageSize, shuffled.size());

        List<String> pageUsernames;
        if (start >= shuffled.size()) {
            pageUsernames = Collections.emptyList();
        } else {
            pageUsernames = shuffled.subList(start, end);
        }

        /**
         * 只查询当前页所需的完整用户实体
         */
        List<User> pageUsers = userRepository.findByUsernameIn(pageUsernames);
        Map<String, User> userMap = new HashMap<>();
        for (User user : pageUsers) {
            userMap.put(user.getUsername(), user);
        }

        List<Map<String, Object>> userList = new ArrayList<>();
        for (String username : pageUsernames) {
            User user = userMap.get(username);
            if (user == null) {
                continue;
            }
            Map<String, Object> userInfo = new HashMap<>();
            userInfo.put("username", user.getUsername());
            userInfo.put("nickname", user.getDisplayName());
            userInfo.put("avatar", user.getAvatar());
            userInfo.put("gender", user.getGender());
            userInfo.put("age", user.getAge());
            userInfo.put("level", user.getLevel());
            userInfo.put("title", user.getTitle());
            userInfo.put("titleName", user.getTitle() != null
                    ? user.getTitle().getDisplayName()
                    : UserTitle.fromLevel(user.getLevel() == null ? 1 : user.getLevel()).getDisplayName());
            userInfo.put("titleColor", user.getTitle() != null
                    ? user.getTitle().getColor()
                    : UserTitle.fromLevel(user.getLevel() == null ? 1 : user.getLevel()).getColor());
            userInfo.put("joinDate", user.getJoinDate());
            userInfo.put("bio", user.getBio());
            userInfo.put("region", user.getRegion());
            userList.add(userInfo);
        }

        result.put("seed", seed);
        result.put("users", userList);
        return result;
    }

    /**
     * ==================== 用户接口能力 ====================
     */

    /**
     * 验证账户号/邮箱 + 密码（修改敏感信息前的前置校验）
     */
    public void verifyCredentials(User credentials) {
        String credential = credentials.getUsername();
        Optional<User> userOpt = userRepository.findByUsername(credential);
        if (userOpt.isEmpty()) {
            userOpt = userRepository.findByEmail(credential);
        }
        if (userOpt.isPresent()
                && passwordEncoder.matches(credentials.getPassword(), userOpt.get().getPassword())) {
            return;
        }
        throw new UnauthorizedException("账户号或密码错误");
    }

    /** 心跳：刷新 Redis 在线状态 TTL */
    public void heartbeat(String username) {
        heartbeatService.processHeartbeat(username);
    }

    /**
     * 勿扰模式开关。
     *
     * <p>客户端在断开常驻连接之前先上报，服务端因此能区分「对方开启了勿扰」与「对方不在线」。</p>
     */
    public void setDnd(String username, Map<String, Object> request) {
        Object raw = request == null ? null : request.get("enabled");
        boolean enabled = Boolean.TRUE.equals(raw) || "true".equalsIgnoreCase(String.valueOf(raw));
        dndService.set(username, enabled);
    }

    /** 检查登录状态（基于 Redis，支持用户名与邮箱） */
    public Map<String, Object> checkLogin(Map<String, String> request) {
        String credential = request.get("username");
        String username = credential;

        /**
         * 如果输入的是邮箱，解析为用户名
         */
        Optional<User> userOpt = userRepository.findByUsername(credential);
        if (userOpt.isEmpty()) {
            userOpt = userRepository.findByEmail(credential);
        }
        if (userOpt.isPresent()) {
            username = userOpt.get().getUsername();
        }

        Map<String, Object> response = new HashMap<>();
        response.put("isOnline", isUserOnline(username));
        if (isUserOnline(username)) {
            response.put("deviceId", getDeviceId(username));
        }
        return response;
    }

    /** 强制登录（顶号） */
    public Map<String, Object> forceLogin(Map<String, String> request) {
        String username = request.get("username");
        String deviceId = request.get("deviceId");

        forceLogin(username, deviceId);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "强制登录成功");
        response.put("deviceId", deviceId);
        return response;
    }

    /** 检查账号封禁状态（支持用户名或邮箱） */
    public Map<String, Object> checkBan(BanCheckRequest request) {
        String credential = request.getCredential();
        if (credential == null || credential.trim().isEmpty()) {
            throw new BusinessException("凭证不能为空");
        }

        Optional<User> userOpt = userRepository.findByUsername(credential);
        if (userOpt.isEmpty()) {
            userOpt = userRepository.findByEmail(credential);
        }

        Map<String, Object> response = new HashMap<>();
        if (userOpt.isPresent()) {
            User user = userOpt.get();
            response.put("isBanned", Boolean.TRUE.equals(user.getIsBanned()));
            response.put("userId", user.getId());
            response.put("username", user.getUsername());
            response.put("nickname", user.getDisplayName());
        } else {
            response.put("isBanned", false);
            response.put("message", "用户不存在");
        }
        return response;
    }

    /** 注册（含 IP 属地记录） */
    public Map<String, Object> register(User user, String clientIp) {
        Map<String, Object> response = new HashMap<>();
        try {
            User savedUser = registerUser(user);
            /**
             * 记录注册时的 IP 属地
             */
            ipRegionService.recordUserRegion(savedUser.getUsername(), clientIp);
            response.put("message", "注册成功");
            response.put("user", savedUser);
            return response;
        } catch (IllegalArgumentException e) {
            /**
             * 捕获用户名已存在的异常
             */
            throw new BusinessException(e.getMessage());
        } catch (Exception e) {
            throw new ServerErrorException("注册失败: " + e.getMessage(), e);
        }
    }

    /** 账号密码登录（签发 token 并下发 HttpOnly Cookie） */
    public Map<String, Object> login(LoginRequest loginRequest,
                                     HttpServletRequest request,
                                     HttpServletResponse response) {
        /**
         * 优先采用客户端上报的设备标识，与 /forceLogin 保持同一套语义。
         * 若服务端每次登录都现生成 UUID，会与 forceLogin 用的客户端 ID 变成两套值。
         */
        String deviceId = loginRequest.getDeviceId();
        if (deviceId == null || deviceId.isBlank()) {
            deviceId = UUID.randomUUID().toString();
        }

        Map<String, String> tokens = loginUser(
                loginRequest.getUsername(),
                loginRequest.getPassword(),
                deviceId
        );
        if (tokens == null) {
            throw new UnauthorizedException("账户号或密码错误");
        }

        /**
         * 记录登录时的 IP 属地（供资料页/管理后台展示）
         */
        ipRegionService.recordUserRegion(loginRequest.getUsername(),
                com.im.pivot.util.IpUtils.getClientIp(request));
        /**
         * refreshToken 不下发到响应体，改存 HttpOnly Cookie（XSS 不可读）
         */
        tokenCookieUtil.setRefreshTokenCookie(response, request, tokens.get("refreshToken"));

        Map<String, Object> responseBody = new HashMap<>();
        responseBody.put("message", "登录成功");
        responseBody.put("accessToken", tokens.get("accessToken"));
        responseBody.put("deviceId", deviceId);
        return responseBody;
    }

    /** 修改密码 */
    public Map<String, Object> changePassword(String username, Map<String, String> request) {
        String oldPassword = request.get("oldPassword");
        String newPassword = request.get("newPassword");

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("用户不存在"));

        /**
         * 验证旧密码
         */
        if (!passwordEncoder.matches(oldPassword, user.getPassword())) {
            throw new UnauthorizedException("原密码不正确");
        }

        /**
         * 验证新密码格式
         */
        if (!newPassword.matches("^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d).{8,}$")) {
            throw new BusinessException("新密码必须包含大小写字母和数字，且长度至少8位");
        }

        /**
         * 更新密码
         */
        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "密码修改成功");
        return response;
    }

    /** 登出（清除在线状态与会话记录，并清理 refreshToken Cookie） */
    public Map<String, Object> logout(String username, String deviceId,
                                      HttpServletRequest request, HttpServletResponse response) {
        logoutUser(username, deviceId);
        /**
         * 清除 HttpOnly refreshToken Cookie
         */
        tokenCookieUtil.clearRefreshTokenCookie(response, request);

        Map<String, Object> responseBody = new HashMap<>();
        responseBody.put("message", "退出登录成功");
        return responseBody;
    }

    /** 用户在线状态 */
    public Map<String, Object> onlineStatus(String username) {
        Map<String, Object> response = new HashMap<>();
        response.put("isOnline", isUserOnline(username));
        return response;
    }

    /** 按账户号查询用户公开资料 */
    public Map<String, Object> searchUser(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("用户不存在"));

        Map<String, Object> userInfo = new HashMap<>();
        userInfo.put("username", user.getUsername());
        userInfo.put("nickname", user.getDisplayName());
        userInfo.put("avatar", user.getAvatar());
        userInfo.put("gender", user.getGender());
        userInfo.put("age", user.getAge());
        userInfo.put("phone", user.getPhone());
        userInfo.put("email", user.getEmail());
        userInfo.put("level", user.getLevel());
        userInfo.put("title", user.getTitle());
        userInfo.put("titleName", user.getTitle() != null ? user.getTitle().getDisplayName()
                : UserTitle.fromLevel(user.getLevel() == null ? 1 : user.getLevel()).getDisplayName());
        userInfo.put("titleColor", user.getTitle() != null ? user.getTitle().getColor()
                : UserTitle.fromLevel(user.getLevel() == null ? 1 : user.getLevel()).getColor());
        userInfo.put("joinDate", user.getJoinDate());
        userInfo.put("bio", user.getBio());
        userInfo.put("region", user.getRegion());
        /**
         * IP 属地（最近登录时记录在 Redis）
         */
        userInfo.put("ipRegion", ipRegionService.getByUsername(username));
        userInfo.put("works", getWorksList(user));

        Map<String, Object> response = new HashMap<>();
        response.put("user", userInfo);
        return response;
    }

    /** 随机推荐：补充用户总数，保持原响应结构 */
    public Map<String, Object> recommendUsersForClient(int page, String currentUsername, Long seed) {
        Map<String, Object> result = recommendUsers(page, currentUsername, seed);
        Map<String, Object> response = new HashMap<>();
        response.put("seed", result.get("seed"));
        response.put("users", result.get("users"));
        response.put("total", ((List<?>) result.get("users")).size());
        return response;
    }
}