package com.im.pivot.service;

import com.im.pivot.dto.BanCheckRequest;
import com.im.pivot.dto.LoginRequest;
import com.im.pivot.entity.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 用户服务类
 */
public interface UserService {
    /**
     * 注册新用户
     * 当users表没有任何账号数据时，默认该用户为超级管理员
     */
    User registerUser(User user);

    /**
     * 检查用户是否已登录（基于Redis）
     */
    Map<String, Object> checkLoginStatus(String username);

    /**
     * 强制登录（基于Redis）
     */
    void forceLogin(String username, String newDeviceId);

    /**
     * 账号密码登录（基于Redis）
     * 支持用户名和邮箱两种方式登录
     * 密码错误次数 >= 5 时锁定账号（Redis KV，TTL 10分钟）
     */
    Map<String, String> loginUser(String credential, String password, String deviceId);

    /**
     * 登出（基于Redis）
     *
     * <p><b>设备归属守卫</b>：会话记录（token 对）与在线标记都是账号维度的。
     * 被顶号的旧设备登出时，它的 deviceId 与当前权威设备不一致 —— 若不拦截，
     * {@code userOffline + invalidate} 会把新设备的在线标记和会话记录一并清掉，
     * 造成新设备 WebSocket 无限「会话已失效」、在线状态错乱。
     * 因此只有权威设备本人（或未携带 deviceId 的请求）才能终结账号会话。</p>
     */
    void logoutUser(String username, String deviceId);

    /**
     * 检测用户是否在线（基于Redis）
     */
    boolean isUserOnline(String username);

    /**
     * 获取用户设备ID（基于Redis）
     */
    String getDeviceId(String username);

    /**
     * 登录时刷新等级与头衔
     * 仅在值真正变化时返回 true,由调用方决定是否落库,避免每次登录都产生一次 UPDATE。
     */
    boolean refreshLevelAndTitle(User user);

    /**
     * 获取用户作品列表
     */
    List<Map<String, String>> getWorksList(User user);

    /**
     * 写入用户作品列表 JSON
     */
    void setWorksList(User user, List<Map<String, String>> worksList);

    /**
     * 获取用户黑名单
     */
    List<String> getBlacklist(User user);

    /**
     * 设置用户黑名单
     */
    void setBlacklist(User user, List<String> blacklist);

    /**
     * 添加用户到黑名单
     */
    void addToBlacklist(User user, String username);

    /**
     * 从黑名单移除用户
     */
    void removeFromBlacklist(User user, String username);

    /**
     * 检查用户是否在黑名单中
     */
    boolean isInBlacklist(User user, String username);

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
    Map<String, Object> recommendUsers(int page, String currentUsername, Long seed);

    /**
     * 验证账户号/邮箱 + 密码（修改敏感信息前的前置校验）
     */
    void verifyCredentials(User credentials);

    /** 心跳：刷新 Redis 在线状态 TTL */
    void heartbeat(String username);

    /**
     * 勿扰模式开关。
     *
     * <p>客户端在断开常驻连接之前先上报，服务端因此能区分「对方开启了勿扰」与「对方不在线」。</p>
     */
    void setDnd(String username, Map<String, Object> request);

    /** 检查登录状态（基于 Redis，支持用户名与邮箱） */
    Map<String, Object> checkLogin(Map<String, String> request);

    /** 强制登录（顶号） */
    Map<String, Object> forceLogin(Map<String, String> request);

    /** 检查账号封禁状态（支持用户名或邮箱） */
    Map<String, Object> checkBan(BanCheckRequest request);

    /** 注册（含 IP 属地记录） */
    Map<String, Object> register(User user, String clientIp);

    /** 账号密码登录（签发 token 并下发 HttpOnly Cookie） */
    Map<String, Object> login(LoginRequest loginRequest,
                                     HttpServletRequest request,
                                     HttpServletResponse response);

    /** 修改密码 */
    Map<String, Object> changePassword(String username, Map<String, String> request);

    /** 登出（清除在线状态与会话记录，并清理 refreshToken Cookie） */
    Map<String, Object> logout(String username, String deviceId,
                                      HttpServletRequest request, HttpServletResponse response);

    /** 用户在线状态 */
    Map<String, Object> onlineStatus(String username);

    /** 按账户号查询用户公开资料 */
    Map<String, Object> searchUser(String username);

    /** 随机推荐：补充用户总数，保持原响应结构 */
    Map<String, Object> recommendUsersForClient(int page, String currentUsername, Long seed);
}
