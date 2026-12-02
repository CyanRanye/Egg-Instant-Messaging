package com.im.pivot.service.impl;

import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.service.*;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.common.result.R;
import com.im.pivot.client.AuthClient;
import com.im.pivot.dto.BanCheckRequest;
import com.im.pivot.dto.CaptchaVerifyResponse;
import com.im.pivot.dto.LoginRequest;
import com.im.pivot.entity.AdminAccount;
import com.im.pivot.entity.User;
import com.im.pivot.handler.GlobalExceptionHandler.AccountLockedException;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.NotFoundException;
import com.im.pivot.handler.GlobalExceptionHandler.ServerErrorException;
import com.im.pivot.handler.GlobalExceptionHandler.UnauthorizedException;
import com.im.pivot.Listener.UserEntityListener;
import com.im.pivot.repository.AdminAccountRepository;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.util.NicknameRules;
import com.im.pivot.util.TokenCookieUtil;
import com.im.pivot.util.UserTitle;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 用户服务类
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {
    private final UserRepository userRepository;
    private final AdminAccountRepository adminAccountRepository;
    private final UserContactRepository userContactRepository;
    private final AuthClient authClient;
    private final OnlineUserService onlineUserService;
    private final EimTokenService eimTokenService;
    private final NicknameService nicknameService;
    private final RedisTemplate<String, Object> redisTemplate;
    private final CaptchaService captchaService;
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

    /**
     * 平台初始化标记：首个用户注册完成后写入。
     * <p>注册路径原本每次都执行 {@code userRepository.count()} 与
     * {@code adminAccountRepository.count()} 判断「是否首个用户」，正常注册不该反复扫描两张表。
     * 标记存在即代表平台已有用户，直接跳过两次 count；标记缺失（首次部署或 Redis 被清空）
     * 才回落到原有 count 判断，判定完成后写入标记。</p>
     */
    private static final String PLATFORM_INITIALIZED_KEY = "platform:initialized";

    /** 随机推荐每页条数（同时作为投影查询的分页大小） */
    private static final int RECOMMEND_PAGE_SIZE = 20;
    /** 单次请求最多探测的页数（首查 1 页 + 补足至多 2 页），保证 DB 查询次数有固定上限 */
    private static final int RECOMMEND_MAX_PROBES = 3;

    @Value("${auth.internal-secret}")
    private String internalSecret;

    /**
     * BCrypt 成本因子。
     *
     * <p>HTTP 压测实测：cost 10 时单次校验约占 70ms CPU，业务节点 32 核在 424 RPS 登录时即被打满，
     * 而网关与 nginx 仅用 0.2 核——登录吞吐完全由这一项决定。cost 8 的校验耗时约为 cost 10 的 1/4，
     * 在暴力破解成本仍远高于收益的前提下换取约 4 倍登录容量。</p>
     *
     * <p>注意：BCrypt 的 cost 写在哈希串里，改这里只影响新生成的哈希；存量 cost 10 的哈希
     * 在校验时仍按自身 cost 执行，登录成功后由 {@link #upgradePasswordIfNeeded} 就地升级。</p>
     */
    private static final int BCRYPT_STRENGTH = 8;

    public BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder(BCRYPT_STRENGTH);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /** 注册新用户。 */
    @Override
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
        // 只有初始化标记缺失时才回源 count：常规注册（平台已有用户）零次 COUNT
        boolean needsInitCheck = !isPlatformInitialized();
        boolean firstUser = needsInitCheck && userRepository.count() == 0;
        User saved = userRepository.save(user);
        nicknameService.put(saved.getUsername(), saved.getDisplayName());
        if (needsInitCheck) {
            /**
             * 平台第一个用户自动成为控制台超管，保证初始化后始终有人能进入控制台
             */
            if (firstUser && adminAccountRepository.count() == 0) {
                AdminAccount account = new AdminAccount();
                account.setUserId(saved.getId());
                account.setIsSuper(true);
                account.setRemark("首个注册用户自动成为超级管理员");
                adminAccountRepository.save(account);
            }
            // 判定完成后写入标记，后续注册不再查两张表
            markPlatformInitialized();
        }
        return saved;
    }

    /** 平台是否已完成初始化（Redis 异常按未初始化处理，回落到原有 count 判断）。 */
    private boolean isPlatformInitialized() {
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(PLATFORM_INITIALIZED_KEY));
        } catch (Exception e) {
            log.warn("读取平台初始化标记失败，回落为首用户判断: {}", e.getMessage());
            return false;
        }
    }

    /** 写入初始化标记；写失败只记日志，不阻断注册。 */
    private void markPlatformInitialized() {
        try {
            redisTemplate.opsForValue().set(PLATFORM_INITIALIZED_KEY, "1");
        } catch (Exception e) {
            log.warn("写入平台初始化标记失败: {}", e.getMessage());
        }
    }

    /** 检查用户是否已登录（基于Redis）。 */
    @Override
    public Map<String, Object> checkLoginStatus(String username) {
        Map<String, Object> result = new HashMap<>();
        boolean alreadyLoggedIn = onlineUserService.isUserOnline(username);
        result.put("alreadyLoggedIn", alreadyLoggedIn);
        if (alreadyLoggedIn) {
            result.put("deviceId", onlineUserService.getDeviceId(username));
        }
        return result;
    }

    /** 强制登录（基于Redis）。 */
    @Override
    public void forceLogin(String username, String newDeviceId) {
        Optional<User> userOptional = userRepository.findByUsername(username);
        userOptional.ifPresent(user -> {
            /**
             * 写入Redis（自动处理顶号检测）
             */
            onlineUserService.userOnline(username, newDeviceId);
        });
    }

    /** 账号密码登录（基于Redis）。 */
    @Override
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
             * 存量密码哈希升级：cost 高于当前配置时按明文重算一次并落库（每账号仅一次）
             */
            upgradePasswordIfNeeded(user, password);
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

    /** 登出（基于Redis）。 */
    @Override
    public void logoutUser(String username, String deviceId) {
        String currentDevice = onlineUserService.getDeviceId(username);
        boolean authoritative = deviceId == null || deviceId.isBlank()
                || deviceId.equals(currentDevice);
        if (!authoritative) {
            return;
        }
        /**
         * 顺序说明（不可调换）：扫码交接以「user:online 为空」作为旧设备已下线的判据。
         * 若先清在线状态再销毁 token，电脑端可能在两者之间就完成了签发，
         * 随后这一步的 invalidate 会把刚写入的 token 删掉 ——
         * 表现为「电脑端提示登录成功，却连不上、刷新也失败」。
         * 因此必须让「在线为空」严格发生在「token 已销毁」之后。
         */
        eimTokenService.invalidate(username);
        onlineUserService.userOffline(username);
        /**
         * 勿扰是随在线客户端存在的临时状态，主动登出必须一起清掉。
         * 否则 DND 标记会在 Redis 里残留（TTL 30 天），下次登录后
         * 其他用户发起密聊 / 语音时会被误判为「对方处于勿扰模式」。
         * 客户端重新登录时会按本地偏好再次上报，不影响用户的勿扰设置。
         */
        dndService.set(username, false);
        /**
         * 主动登出必须同时关闭已建立的 WebSocket：只清在线状态的话，
         * 客户端漏关或心跳仍在，连接会一直挂在服务端，登录页出现「幽灵连接」
         */
        SessionRegistry registry = SessionRegistry.get();
        if (registry != null) {
            registry.closeUserSessions(username);
        }
    }

    /** 检测用户是否在线（基于Redis）。 */
    @Override
    public boolean isUserOnline(String username) {
        return onlineUserService.isUserOnline(username);
    }

    /** 获取用户设备ID（基于Redis）。 */
    @Override
    public String getDeviceId(String username) {return onlineUserService.getDeviceId(username);}

    /** 登录时刷新等级与头衔。 */
    @Override
    public boolean refreshLevelAndTitle(User user) {
        Integer oldLevel = user.getLevel();
        UserTitle oldTitle = user.getTitle();
        UserEntityListener.applyLevelAndTitle(user);
        return !Objects.equals(oldLevel, user.getLevel()) || oldTitle != user.getTitle();
    }

    /** 获取用户作品列表。 */
    @Override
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

    /** 写入用户作品列表 JSON。 */
    @Override
    public void setWorksList(User user, List<Map<String, String>> worksList) {
        try {
            user.setWorks(OBJECT_MAPPER.writeValueAsString(worksList));
        } catch (IOException e) {
            e.printStackTrace();
            user.setWorks("[]");
        }
    }

    /** 获取用户黑名单。 */
    @Override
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

    /** 设置用户黑名单。 */
    @Override
    public void setBlacklist(User user, List<String> blacklist) {
        try {
            user.setBlacklist(OBJECT_MAPPER.writeValueAsString(blacklist));
        } catch (IOException e) {
            e.printStackTrace();
            user.setBlacklist("[]");
        }
    }

    /** 添加用户到黑名单。 */
    @Override
    public void addToBlacklist(User user, String username) {
        List<String> currentBlacklist = getBlacklist(user);
        if (!currentBlacklist.contains(username)) {
            currentBlacklist.add(username);
            setBlacklist(user, currentBlacklist);
        }
    }

    /** 从黑名单移除用户。 */
    @Override
    public void removeFromBlacklist(User user, String username) {
        List<String> currentBlacklist = getBlacklist(user);
        currentBlacklist.remove(username);
        setBlacklist(user, currentBlacklist);
    }

    /** 检查用户是否在黑名单中。 */
    @Override
    public boolean isInBlacklist(User user, String username) {
        return getBlacklist(user).contains(username);
    }

    /**
     * 64 位种子的可复现混淆（SplitMix64 终混函数），让相邻 seed 也能落到不同页，
     * 同时保证「同 seed + page」永远取到同一批候选人。
     */
    private static long mix(long seed) {
        long z = seed + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** 随机推荐用户列表。 */
    @Override
    public Map<String, Object> recommendUsers(int page, String currentUsername, Long seed) {
        Map<String, Object> result = new HashMap<>();

        long total = userRepository.count();
        if (total <= 0) {
            result.put("seed", seed);
            result.put("users", Collections.emptyList());
            return result;
        }

        /**
         * 首次请求生成不可预测的种子；同 seed + page 必须得到稳定结果
         */
        if (seed == null) {
            seed = new SecureRandom().nextLong();
        }

        /**
         * 页号越界直接返回空：不能取模回绕到前面的页，否则客户端「永远有下一页」且内容循环
         */
        int totalPages = (int) ((total + RECOMMEND_PAGE_SIZE - 1) / RECOMMEND_PAGE_SIZE);
        int requestedPage = Math.max(page, 1);
        if (requestedPage > totalPages) {
            result.put("seed", seed);
            result.put("users", Collections.emptyList());
            return result;
        }

        /**
         * 查询当前用户的好友用户名集合，用于排除已添加的好友
         */
        Set<String> friendUsernames = currentUsername != null
                ? new HashSet<>(userContactRepository.findContactUsernamesByUsername(currentUsername))
                : Collections.emptySet();

        /**
         * 用 seed 混算出起始页，第 page 页在其上顺序偏移：不再是「全量拉取 + 全量 shuffle」，
         * 每次请求只按随机页号做一次索引扫描，耗时与用户总量解耦
         */
        int firstPage = (int) Math.floorMod(mix(seed) + requestedPage - 1, (long) totalPages);

        /**
         * 命中自己/好友较多时确定性顺序探测后续页补足；探测页数固定上限，不随用户总量增长
         */
        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        Set<Integer> probedPages = new HashSet<>();
        int maxProbes = Math.min(RECOMMEND_MAX_PROBES, totalPages);
        for (int probe = 0; probe < maxProbes && candidates.size() < RECOMMEND_PAGE_SIZE; probe++) {
            int pageIndex = (int) Math.floorMod((long) firstPage + probe, (long) totalPages);
            if (!probedPages.add(pageIndex)) {
                break;
            }
            Page<String> userPage = userRepository.findAllUsernames(
                    PageRequest.of(pageIndex, RECOMMEND_PAGE_SIZE));
            for (String username : userPage.getContent()) {
                if (username == null) {
                    continue;
                }
                if (currentUsername != null && username.equals(currentUsername)) {
                    continue;
                }
                if (friendUsernames.contains(username)) {
                    continue;
                }
                candidates.add(username);
                if (candidates.size() >= RECOMMEND_PAGE_SIZE) {
                    break;
                }
            }
        }

        if (candidates.isEmpty()) {
            result.put("seed", seed);
            result.put("users", Collections.emptyList());
            return result;
        }

        List<String> pageUsernames = new ArrayList<>(candidates);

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

    /** 校验账户号或邮箱与密码。 */
    @Override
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

    /** 心跳：刷新 Redis 在线状态 TTL。 */
    @Override
    public void heartbeat(String username) {
        heartbeatService.processHeartbeat(username);
    }

    /** 勿扰模式开关。 */
    @Override
    public void setDnd(String username, Map<String, Object> request) {
        Object raw = request == null ? null : request.get("enabled");
        boolean enabled = Boolean.TRUE.equals(raw) || "true".equalsIgnoreCase(String.valueOf(raw));
        dndService.set(username, enabled);
    }

    /** 检查登录状态（基于 Redis，支持用户名与邮箱）。 */
    @Override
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

    /** 强制登录（顶号）。 */
    @Override
    public Map<String, Object> forceLogin(Map<String, String> request) {
        String username = request.get("username");
        String deviceId = request.get("deviceId");

        forceLogin(username, deviceId);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "强制登录成功");
        response.put("deviceId", deviceId);
        return response;
    }

    /** 检查账号封禁状态（支持用户名或邮箱）。 */
    @Override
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

    /** 注册（含 IP 属地记录）。 */
    @Override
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

    /** 账号密码登录（签发 token 并下发 HttpOnly Cookie）。 */
    @Override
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

        /**
         * 人机验证前置：没有有效凭证直接拒绝（428），且不进入密码校验。
         * 放在密码校验之前，登录接口才不能被当作「密码是否正确」的探针。
         */
        captchaService.requirePass(loginRequest.getCaptchaToken(), deviceId);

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

        /**
         * 登录成功即续期免验证凭证：活跃设备不会被 7 天有效期打断，
         * 长期不用的设备到期后自然需要重新验证。续期失败不影响登录。
         */
        CaptchaVerifyResponse renewedCaptcha = captchaService.renewPass(loginRequest.getCaptchaToken(), deviceId);
        if (renewedCaptcha != null) {
            responseBody.put("captchaToken", renewedCaptcha.getToken());
            responseBody.put("captchaExpiresAt", renewedCaptcha.getExpiresAt());
        }
        return responseBody;
    }

    /**
     * 登录成功后把高 cost 的存量哈希升级到当前 {@link #BCRYPT_STRENGTH}。
     *
     * <p>BCrypt 的成本因子编在哈希串里，改编码器强度不会自动作用于老数据；
     * 这里在校验已通过的前提下用明文重算并保存，把升级成本摊到各账号的下一次登录
     * （每个账号只发生一次）。升级失败不影响本次登录。</p>
     */
    private void upgradePasswordIfNeeded(User user, String plainPassword) {
        try {
            // 注意不能直接用 passwordEncoder.upgradeEncoding()：它只在「哈希弱于配置」时返回 true，
            // 而这里要处理的是相反的情况——存量 cost 更高、需要降到当前成本。
            if (hashStrength(user.getPassword()) <= BCRYPT_STRENGTH) {
                return;
            }
            user.setPassword(passwordEncoder.encode(plainPassword));
            userRepository.save(user);
        } catch (Exception e) {
            log.warn("密码哈希升级失败（不影响本次登录）: {}", e.getMessage());
        }
    }

    /**
     * 读取 bcrypt 哈希串里的成本因子（{@code $2a$10$...} → 10）。
     *
     * @return 无法识别时返回 {@link Integer#MAX_VALUE}，调用方按「不需要升级」处理，
     *         避免对非 bcrypt 的历史数据反复重算
     */
    private static int hashStrength(String hash) {
        if (hash == null || hash.length() < 7 || hash.charAt(0) != '$' || hash.charAt(3) != '$') {
            return Integer.MAX_VALUE;
        }
        try {
            return Integer.parseInt(hash.substring(4, 6));
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }

    /** 修改密码。 */
    @Override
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

    /** 登出（清除在线状态与会话记录，并清理 refreshToken Cookie）。 */
    @Override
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

    /** 用户在线状态。 */
    @Override
    public Map<String, Object> onlineStatus(String username) {
        Map<String, Object> response = new HashMap<>();
        response.put("isOnline", isUserOnline(username));
        return response;
    }

    /** 按账户号查询用户公开资料。 */
    @Override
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

    /** 随机推荐用户并补充当前页数量（total 即本次返回条数，非用户总数）。 */
    @Override
    public Map<String, Object> recommendUsersForClient(int page, String currentUsername, Long seed) {
        Map<String, Object> result = recommendUsers(page, currentUsername, seed);
        Map<String, Object> response = new HashMap<>();
        response.put("seed", result.get("seed"));
        response.put("users", result.get("users"));
        response.put("total", ((List<?>) result.get("users")).size());
        return response;
    }
}