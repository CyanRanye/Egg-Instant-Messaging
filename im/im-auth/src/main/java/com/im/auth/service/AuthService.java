package com.im.auth.service;

import com.im.auth.util.JwtTokenUtil;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

/**
 * 认证服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {
    private final JwtTokenUtil jwtTokenUtil;
    private static final DateTimeFormatter DTF = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 登出：清除 refreshToken HttpOnly Cookie（无鉴权，供前端登出时兜底调用）
     */
    public void logout(HttpServletResponse response) {
        response.addHeader("Set-Cookie",
                "refreshToken=; Path=/; HttpOnly; Secure; SameSite=Lax; Max-Age=0");
    }

    /**
     * 登录：校验账户号后签发一对 Token；账户号为空白时返回 null
     */
    public Map<String, String> login(Map<String, String> request) {
        String username = request == null ? null : request.get("username");
        if (username == null || username.trim().isEmpty()) {
            return null;
        }
        return generateTokens(username);
    }

    /**
     * 刷新JWT令牌
     *
     * @param authorization 携带 Bearer 前缀的刷新令牌
     * @return 新的 Token 对；refreshToken 无效时返回 null
     */
    public Map<String, String> refresh(String authorization) {
        return refreshToken(authorization.replace("Bearer ", ""));
    }

    /**
     * 验证JWT令牌
     * @param token JWT令牌
     * @return 如果令牌有效则返回用户名，否则返回null
     */
    public String validateToken(String token) {
        if (jwtTokenUtil.validateToken(token)) {
            return jwtTokenUtil.getUsernameFromToken(token);
        }
        return null;
    }

    /**
     * 生成JWT令牌对
     * @param username 用户名
     * @return 包含accessToken和refreshToken的Map
     */
    public Map<String, String> generateTokens(String username) {
        String accessToken = jwtTokenUtil.generateAccessToken(username);
        String refreshToken = jwtTokenUtil.generateRefreshToken(username);
        Map<String, String> tokens = new HashMap<>();
        tokens.put("accessToken", accessToken);
        tokens.put("refreshToken", refreshToken);
        return tokens;
    }

    /**
     * 刷新换JWT令牌
     * @param refreshToken 刷新令牌
     * @return 包含新accessToken和新refreshToken的Map
     */
    public Map<String, String> refreshToken(String refreshToken) {
        if (jwtTokenUtil.validateToken(refreshToken)) {
            String username = jwtTokenUtil.getUsernameFromToken(refreshToken);
            String newAccessToken = jwtTokenUtil.generateAccessToken(username);
            String newRefreshToken = jwtTokenUtil.generateRefreshToken(username);

            String now = LocalDateTime.now().format(DTF);
            log.info("[Token轮换] 用户: {} | 新accessToken: {}... | 新refreshToken: {}... | 时间: {}",
                    username,
                    newAccessToken.substring(Math.max(0, newAccessToken.length() - 20)),
                    newRefreshToken.substring(Math.max(0, newRefreshToken.length() - 20)),
                    now);

            Map<String, String> tokens = new HashMap<>();
            tokens.put("accessToken", newAccessToken);
            tokens.put("refreshToken", newRefreshToken);
            tokens.put("username", username);
            return tokens;
        }
        log.warn("[Token轮换] 失败 - refreshToken无效");
        return null;
    }
}