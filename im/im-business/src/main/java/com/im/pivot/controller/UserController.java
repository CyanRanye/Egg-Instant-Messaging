package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.R;
import com.im.pivot.dto.BanCheckRequest;
import com.im.pivot.dto.LoginRequest;
import com.im.pivot.dto.RecommendUsersRequest;
import com.im.pivot.entity.User;
import com.im.pivot.service.LoginLocationAlertService;
import com.im.pivot.service.UserService;
import com.im.pivot.util.IpUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 用户控制器
 */
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {
    private final UserService userService;
    private final LoginLocationAlertService loginLocationAlertService;

    /**
     * 修改验证凭证接口，使用BCrypt验证（支持用户名和邮箱）
     */
    @PostMapping("/verifyCredentials")
    @EncryptedApi
    public R<?> verifyCredentials(@RequestBody User user) {
        userService.verifyCredentials(user);
        return R.ok();
    }

    /**
     * 心跳接口
     */
    @PostMapping("/heartbeat")
    public R<?> heartbeat(@RequestHeader("X-Username") String username) {
        userService.heartbeat(username);
        return R.ok();
    }

    /**
     * 勿扰模式开关。
     */
    @PostMapping("/dnd")
    public R<?> setDnd(@RequestHeader("X-Username") String username,
                       @RequestBody Map<String, Object> request) {
        userService.setDnd(username, request);
        return R.ok();
    }

    /**
     * 检查登录状态接口（基于Redis，支持用户名和邮箱）
     */
    @PostMapping("/checkLogin")
    @EncryptedApi
    public R<Map<String, Object>> checkLogin(@RequestBody Map<String, String> request) {
        return R.ok(userService.checkLogin(request));
    }

    /**
     * 登录异地检测接口（登录成功后由前端预加载页触发）
     */
    @PostMapping("/remote-login/check")
    @EncryptedApi
    public R<Map<String, Object>> checkLoginLocation(@RequestHeader("X-Username") String username,
                                                     HttpServletRequest request) {
        return R.ok(loginLocationAlertService.checkAfterLogin(username,
                IpUtils.getClientIp(request), request.getHeader("User-Agent")));
    }

    /**
     * 清除异地登录快照（关闭异地登录提醒时调用）
     */
    @PostMapping("/remote-login/snapshot")
    @EncryptedApi
    public R<?> clearRemoteLoginSnapshot(@RequestHeader("X-Username") String username) {
        loginLocationAlertService.clearSnapshot(username);
        return R.ok();
    }

    /**
     * 强制登录接口
     */
    @PostMapping("/forceLogin")
    @EncryptedApi
    public R<Map<String, Object>> forceLogin(@RequestBody Map<String, String> request) {
        return R.ok(userService.forceLogin(request));
    }

    /**
     * 检查账号封禁状态（POST，支持用户名或邮箱）
     */
    @PostMapping("/check-ban")
    @EncryptedApi
    public R<Map<String, Object>> checkBan(@RequestBody BanCheckRequest request) {
        return R.ok(userService.checkBan(request));
    }

    /**
     * 注册接口
     */
    @PostMapping("/register")
    @EncryptedApi
    public R<Map<String, Object>> register(@RequestBody User user, HttpServletRequest request) {
        return R.created(userService.register(user, IpUtils.getClientIp(request)));
    }

    /**
     * 登录接口（设置在线状态）
     */
    @PostMapping("/login")
    @EncryptedApi
    public R<Map<String, Object>> login(@RequestBody LoginRequest loginRequest,
                                        HttpServletRequest request,
                                        HttpServletResponse response) {
        return R.ok(userService.login(loginRequest, request, response));
    }

    /**
     * 修改密码
     */
    @PostMapping("/changePassword")
    @EncryptedApi
    public R<Map<String, Object>> changePassword(
            @RequestHeader("X-Username") String username,
            @RequestBody Map<String, String> request) {
        return R.ok(userService.changePassword(username, request));
    }

    /**
     * 登出接口
     * deviceId 用 query 传递（请求体不走 @EncryptedRequestBody 时会被前端加密，无法直接解析）
     */
    @PostMapping("/logout")
    public R<Map<String, Object>> logout(@RequestHeader("X-Username") String username,
                                         @RequestParam(value = "deviceId", required = false) String deviceId,
                                         HttpServletRequest request,
                                         HttpServletResponse response) {
        return R.ok(userService.logout(username, deviceId, request, response));
    }

    /**
     * 检查用户在线状态接口
     */
    @GetMapping("/{username}/isOnline")
    @EncryptedApi
    public R<Map<String, Object>> isOnline(@PathVariable String username) {
        return R.ok(userService.onlineStatus(username));
    }

    /**
     * 搜索用户接口
     */
    @GetMapping("/search/{username}")
    @EncryptedApi
    public R<Map<String, Object>> searchUser(
            @RequestHeader("X-Username") String currentUser,
            @PathVariable String username) {
        return R.ok(userService.searchUser(username));
    }

    /**
     * 用户推荐接口
     */
    @PostMapping("/recommend")
    @EncryptedApi
    public R<Map<String, Object>> recommendUsers(@RequestBody RecommendUsersRequest request,
                                                 @RequestHeader("X-Username") String currentUsername) {
        return R.ok(userService.recommendUsersForClient(
                request.getPage(), currentUsername, request.getSeed()));
    }
}
