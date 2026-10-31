package com.im.pivot.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.common.crypto.EncryptedApi;
import com.im.pivot.dto.BanCheckRequest;
import com.im.pivot.dto.LoginRequest;
import com.im.pivot.dto.RecommendUsersRequest;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.UserService;
import com.im.pivot.entity.User;
import com.im.pivot.util.UserTitle;
import com.im.pivot.service.HeartbeatService;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.DndService;
import com.im.pivot.util.IpUtils;
import com.im.pivot.util.TokenCookieUtil;
import com.im.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.*;

/**
 * 用户控制器
 */
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {
    private final UserService userService;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;
    private final HeartbeatService heartbeatService;
    private final IpRegionService ipRegionService;
    private final DndService dndService;
    private final TokenCookieUtil tokenCookieUtil;

    // 修改验证凭证接口，使用BCrypt验证（支持用户名和邮箱）
    @PostMapping("/verifyCredentials")
    @EncryptedApi
    public R<?> verifyCredentials(@RequestBody User user) {
        Optional<User> userOpt = userRepository.findByUsername(user.getUsername());
        if (userOpt.isEmpty()) {
            userOpt = userRepository.findByEmail(user.getUsername());
        }
        if(userOpt.isPresent()) {
            User dbUser = userOpt.get();
            if (userService.passwordEncoder.matches(user.getPassword(), dbUser.getPassword())) {
                return R.ok();
            }
        }
        return R.unauthorized("账户号或密码错误");
    }

    // 心跳接口
    @PostMapping("/heartbeat")
    public R<?> heartbeat(@RequestHeader("X-Username") String username) {
        heartbeatService.processHeartbeat(username);
        return R.ok();
    }

    /**
     * 勿扰模式开关。
     *
     * <p>客户端在断开常驻连接之前先上报，服务端因此能区分「对方开启了勿扰」与「对方不在线」：
     * 否则勿扰用户断连后在语音在线表里等同离线，主叫只会看到「对方不在线」。</p>
     */
    @PostMapping("/dnd")
    public R<?> setDnd(@RequestHeader("X-Username") String username,
                       @RequestBody Map<String, Object> request) {
        Object raw = request.get("enabled");
        boolean enabled = Boolean.TRUE.equals(raw) || "true".equalsIgnoreCase(String.valueOf(raw));
        dndService.set(username, enabled);
        return R.ok();
    }

    // 检查登录状态接口（基于Redis，支持用户名和邮箱）
    @PostMapping("/checkLogin")
    @EncryptedApi
    public R<Map<String, Object>> checkLogin(@RequestBody Map<String, String> request) {
        String credential = request.get("username");
        String username = credential;

        // 如果输入的是邮箱，解析为用户名
        Optional<User> userOpt = userRepository.findByUsername(credential);
        if (userOpt.isEmpty()) {
            userOpt = userRepository.findByEmail(credential);
        }
        if (userOpt.isPresent()) {
            username = userOpt.get().getUsername();
        }

        Map<String, Object> response = new HashMap<>();
        response.put("isOnline", userService.isUserOnline(username));
        if (userService.isUserOnline(username)) {
            response.put("deviceId", userService.getDeviceId(username));
        }

        return R.ok(response);
    }

    // 强制登录接口
    @PostMapping("/forceLogin")
    @EncryptedApi
    public R<Map<String, Object>> forceLogin(@RequestBody Map<String, String> request) {
        Map<String, Object> response = new HashMap<>();
        String username = request.get("username");
        String deviceId = request.get("deviceId");

        userService.forceLogin(username, deviceId);

        response.put("message", "强制登录成功");
        response.put("deviceId", deviceId);
        return R.ok(response);
    }

    // 检查账号封禁状态（POST，支持用户名或邮箱）
    @PostMapping("/check-ban")
    @EncryptedApi
    public R<Map<String, Object>> checkBan(@RequestBody BanCheckRequest request) {
        Map<String, Object> response = new HashMap<>();
        String credential = request.getCredential();

        if (credential == null || credential.trim().isEmpty()) {
            return R.badRequest("凭证不能为空");
        }

        Optional<User> userOpt = userRepository.findByUsername(credential);
        if (userOpt.isEmpty()) {
            userOpt = userRepository.findByEmail(credential);
        }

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

        return R.ok(response);
    }

    // 注册接口
    @PostMapping("/register")
    @EncryptedApi
    public R<Map<String, Object>> register(@RequestBody User user, HttpServletRequest request) {
        Map<String, Object> response = new HashMap<>();
        try {
            User savedUser = userService.registerUser(user);
            // 记录注册时的 IP 属地
            ipRegionService.recordUserRegion(savedUser.getUsername(), IpUtils.getClientIp(request));
            response.put("message", "注册成功");
            response.put("user", savedUser);
            return R.created(response);
        } catch (IllegalArgumentException e) {
            // 捕获用户名已存在的异常
            return R.badRequest(e.getMessage());
        } catch (Exception e) {
            // 其他异常
            return R.error("注册失败: " + e.getMessage());
        }
    }

    // 登录接口（设置在线状态）
    @PostMapping("/login")
    @EncryptedApi
    public R<Map<String, Object>> login(@RequestBody LoginRequest loginRequest, HttpServletRequest request,
                                                     HttpServletResponse response) {
        Map<String, Object> responseBody = new HashMap<>();
        // 优先采用客户端上报的设备标识，与 /forceLogin 保持同一套语义。
        // 若服务端每次登录都现生成 UUID，会与 forceLogin 用的客户端 ID 变成两套值：
        // 一次「强制登录」会连着写两次不同的 deviceId，第二次还会触发一次空的踢人广播。
        String deviceId = loginRequest.getDeviceId();
        if (deviceId == null || deviceId.isBlank()) {
            deviceId = UUID.randomUUID().toString();
        }

        Map<String, String> tokens = userService.loginUser(
                loginRequest.getUsername(),
                loginRequest.getPassword(),
                deviceId
        );
        if (tokens != null) {
            // 记录登录时的 IP 属地（供资料页/管理后台展示）
            ipRegionService.recordUserRegion(loginRequest.getUsername(), IpUtils.getClientIp(request));
            // refreshToken 不下发到响应体，改存 HttpOnly Cookie（XSS 不可读）
            tokenCookieUtil.setRefreshTokenCookie(response, request, tokens.get("refreshToken"));
            responseBody.put("message", "登录成功");
            responseBody.put("accessToken", tokens.get("accessToken"));
            responseBody.put("deviceId", deviceId);
            return R.ok(responseBody);
        } else {
            return R.unauthorized("账户号或密码错误");
        }
    }

    // 修改密码
    @PostMapping("/changePassword")
    @EncryptedApi
    public R<Map<String, Object>> changePassword(
            @RequestHeader("X-Username") String username,
            @RequestBody Map<String, String> request) {

        Map<String, Object> response = new HashMap<>();
        String oldPassword = request.get("oldPassword");
        String newPassword = request.get("newPassword");

        Optional<User> userOpt = userRepository.findByUsername(username);
        if (!userOpt.isPresent()) {
            return R.notFound("用户不存在");
        }

        User user = userOpt.get();

        // 验证旧密码
        if (!userService.passwordEncoder.matches(oldPassword, user.getPassword())) {
            return R.unauthorized("原密码不正确");
        }

        // 验证新密码格式
        if (!newPassword.matches("^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d).{8,}$")) {
            return R.badRequest("新密码必须包含大小写字母和数字，且长度至少8位");
        }

        // 更新密码
        user.setPassword(userService.passwordEncoder.encode(newPassword));
        userRepository.save(user);

        response.put("message", "密码修改成功");
        return R.ok(response);
    }

    // 登出接口
    // deviceId 用 query 传递（请求体不走 @EncryptedRequestBody 时会被前端加密，无法直接解析）
    @PostMapping("/logout")
    public R<Map<String, Object>> logout(@RequestHeader("X-Username") String username,
                                                  @RequestParam(value = "deviceId", required = false) String deviceId,
                                                  HttpServletRequest request,
                                                  HttpServletResponse response) {
        Map<String, Object> responseBody = new HashMap<>();
        userService.logoutUser(username, deviceId);
        // 清除 HttpOnly refreshToken Cookie
        tokenCookieUtil.clearRefreshTokenCookie(response, request);
        responseBody.put("message", "退出登录成功");
        return R.ok(responseBody);
    }

    // 检查用户在线状态接口
    @GetMapping("/{username}/isOnline")
    @EncryptedApi
    public R<Map<String, Object>> isOnline(@PathVariable String username) {
        Map<String, Object> response = new HashMap<>();
        boolean isOnline = userService.isUserOnline(username);
        response.put("isOnline", isOnline);
        return R.ok(response);
    }

    // 搜索用户接口
    @GetMapping("/search/{username}")
    @EncryptedApi
    public R<Map<String, Object>> searchUser(
            @RequestHeader("X-Username") String currentUser,
            @PathVariable String username) {

        Map<String, Object> response = new HashMap<>();

        Optional<User> userOpt = userRepository.findByUsername(username);
        if (!userOpt.isPresent()) {
            return R.notFound("用户不存在");
        }

        User user = userOpt.get();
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
        userInfo.put("titleName", user.getTitle() != null ? user.getTitle().getDisplayName() : UserTitle.fromLevel(user.getLevel() == null ? 1 : user.getLevel()).getDisplayName());
        userInfo.put("titleColor", user.getTitle() != null ? user.getTitle().getColor() : UserTitle.fromLevel(user.getLevel() == null ? 1 : user.getLevel()).getColor());
        userInfo.put("joinDate", user.getJoinDate());
        userInfo.put("bio", user.getBio());
        userInfo.put("region", user.getRegion());
        // IP 属地（最近登录时记录在 Redis）
        userInfo.put("ipRegion", ipRegionService.getByUsername(username));

        try {
            List<Map<String, String>> works = user.getWorks() != null ?
                    objectMapper.readValue(user.getWorks(), new TypeReference<List<Map<String, String>>>() {}) :
                    new ArrayList<>();
            userInfo.put("works", works);
        } catch (IOException e) {
            userInfo.put("works", new ArrayList<>());
        }

        response.put("user", userInfo);
        return R.ok(response);
    }

    // 用户推荐接口
    @PostMapping("/recommend")
    @EncryptedApi
    public R<Map<String, Object>> recommendUsers(@RequestBody RecommendUsersRequest request,
                                                  @RequestHeader("X-Username") String currentUsername) {
        Map<String, Object> result = userService.recommendUsers(request.getPage(), currentUsername, request.getSeed());
        Map<String, Object> response = new HashMap<>();
        response.put("seed", result.get("seed"));
        response.put("users", result.get("users"));
        response.put("total", ((List<?>) result.get("users")).size());
        return R.ok(response);
    }
}