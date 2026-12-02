package com.im.pivot.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.entity.User;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.LoginLocationAlertService;
import com.im.pivot.util.IpRegionUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

/**
 * 登录异地检测服务。
 * 上次登录快照存 Redis（user:lastlogin:{username}），每日提醒额度存
 * login:alert:daily:{username}:{date}，服务启动时由 RedisCacheCleaner 清理额度键。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoginLocationAlertServiceImpl implements LoginLocationAlertService {
    static final String BASELINE_PREFIX = "user:lastlogin:";
    static final String DAILY_PREFIX = "login:alert:daily:";
    static final int DAILY_LIMIT = 2;

    private static final Duration BASELINE_TTL = Duration.ofDays(5);
    private static final DateTimeFormatter DTF = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final StringRedisTemplate stringRedisTemplate;
    private final UserRepository userRepository;
    private final IpRegionUtil ipRegionUtil;
    private final LoginAlertMailService loginAlertMailService;
    private final ObjectMapper objectMapper;

    @Override
    public Map<String, Object> checkAfterLogin(String username, String ip, String userAgent) {
        Map<String, Object> result = new HashMap<>();
        result.put("changed", false);
        try {
            IpRegionUtil.IpLocation current = ipRegionUtil.resolve(ip);
            if (current == null) {
                log.debug("[异地登录] 属地无法解析，跳过检测: username={}", username);
                return result;
            }
            User user = userRepository.findByUsername(username).orElse(null);
            if (user == null) {
                log.warn("[异地登录] 用户不存在: username={}", username);
                return result;
            }

            LastLogin previous = readBaseline(username);
            boolean same = isSameLocation(previous, current);
            saveBaseline(username, current);

            result.put("currentLocation", current.displayName());
            result.put("previousLocation", previous == null ? null : previousDisplay(previous));

            if (same || previous == null) {
                return result;
            }
            result.put("changed", true);

            String email = user.getEmail();
            if (email == null || email.isBlank()) {
                log.info("[异地登录] 用户未绑定邮箱，仅记录不提醒: username={}", username);
                return result;
            }

            int count = incrementDailyCount(username);
            if (count > DAILY_LIMIT) {
                log.warn("[异地登录] 今日提醒额度已用完: username={}, count={}", username, count);
                return result;
            }

            String now = LocalDateTime.now().format(DTF);
            loginAlertMailService.sendAlert(email, user.getDisplayName(), current.displayName(),
                    previousDisplay(previous), previous.loginTime(), now, summarizeDevice(userAgent));
            result.put("warned", true);
            log.info("[异地登录] 已触发提醒: username={}, {} -> {}", username,
                    previousDisplay(previous), current.displayName());
        } catch (Exception e) {
            log.error("[异地登录] 检测异常，不影响登录: username={}, 原因={}", username, e.getMessage(), e);
        }
        return result;
    }

    /** 清除该用户的登录快照，关闭提醒后 Redis 不再保留该用户的属地键。 */
    @Override
    public void clearSnapshot(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        try {
            stringRedisTemplate.delete(BASELINE_PREFIX + username);
            log.info("[异地登录] 已清除登录快照: username={}", username);
        } catch (Exception e) {
            log.warn("[异地登录] 清除登录快照失败: username={}, 原因={}", username, e.getMessage());
        }
    }

    /** 上次与本次是否仍属同一城市；信息不足时按省份、再按国家降级比较。 */
    static boolean isSameLocation(LastLogin previous, IpRegionUtil.IpLocation current) {
        if (previous == null || current == null) {
            return true;
        }
        if (previous.cityKey() != null && current.cityKey() != null) {
            return previous.cityKey().equals(current.cityKey());
        }
        if (previous.province() != null && current.province() != null) {
            return previous.province().equals(current.province());
        }
        if (previous.country() != null && current.country() != null) {
            return previous.country().equals(current.country());
        }
        return true;
    }

    private LastLogin readBaseline(String username) {
        try {
            String json = stringRedisTemplate.opsForValue().get(BASELINE_PREFIX + username);
            if (json == null || json.isBlank()) {
                return null;
            }
            return objectMapper.readValue(json, LastLogin.class);
        } catch (Exception e) {
            log.warn("[异地登录] 读取上次登录快照失败: username={}, 原因={}", username, e.getMessage());
            return null;
        }
    }

    private void saveBaseline(String username, IpRegionUtil.IpLocation location) {
        try {
            LastLogin snapshot = new LastLogin(location.country(), location.province(),
                    location.cityKey(), location.displayName(), LocalDateTime.now().format(DTF));
            stringRedisTemplate.opsForValue().set(BASELINE_PREFIX + username,
                    objectMapper.writeValueAsString(snapshot), BASELINE_TTL);
        } catch (Exception e) {
            log.warn("[异地登录] 写入上次登录快照失败: username={}, 原因={}", username, e.getMessage());
        }
    }

    private int incrementDailyCount(String username) {
        String key = DAILY_PREFIX + username + ":" + LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
        Long count = stringRedisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            stringRedisTemplate.expire(key, Duration.ofDays(1));
        }
        return count == null ? 0 : count.intValue();
    }

    private String previousDisplay(LastLogin previous) {
        if (previous == null) {
            return null;
        }
        if (previous.displayName() != null && !previous.displayName().isBlank()) {
            return previous.displayName();
        }
        return previous.province() != null ? previous.province() : previous.country();
    }

    /** 从 User-Agent 提取操作系统与浏览器，避免邮件里出现冗长原文。 */
    static String summarizeDevice(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return "未知设备";
        }
        String os = null;
        if (userAgent.contains("Windows NT")) {
            os = "Windows";
        } else if (userAgent.contains("Android")) {
            os = "Android";
        } else if (userAgent.contains("iPhone") || userAgent.contains("iPad") || userAgent.contains("iOS")) {
            os = "iOS";
        } else if (userAgent.contains("Mac OS X") || userAgent.contains("Macintosh")) {
            os = "macOS";
        } else if (userAgent.contains("Linux")) {
            os = "Linux";
        }

        /**
         * 自有客户端必须在浏览器分支之前判定。
         *
         * Electron 外壳与 Flutter 应用的 UA 同样带 Chrome/、Safari/ 等片段，
         * 放在后面就永远命中不了 —— 这正是「用 EIM 电脑客户端登录，登录提醒
         * 却写成 Windows · Chrome」的原因。桌面端的标记由 desktop/main.js
         * 通过 app.userAgentFallback 注入（Electron/<ver> EIMPC/<ver>）。
         */
        if (userAgent.contains("EIMPC") || userAgent.contains("Electron/")) {
            return os == null ? "EIM PC 客户端" : "EIM PC 客户端（" + os + "）";
        }
        if (userAgent.contains("Dart/")) {
            return os == null ? "EIM 手机客户端" : "EIM 手机客户端（" + os + "）";
        }

        String browser = null;
        if (userAgent.contains("Edg/")) {
            browser = "Edge";
        } else if (userAgent.contains("Firefox/")) {
            browser = "Firefox";
        } else if (userAgent.contains("Chrome/")) {
            browser = "Chrome";
        } else if (userAgent.contains("Safari/")) {
            browser = "Safari";
        }

        if (os == null && browser == null) {
            return userAgent.length() > 60 ? userAgent.substring(0, 60) + "..." : userAgent;
        }
        return (os == null ? "其他系统" : os) + " · " + (browser == null ? "其他浏览器" : browser);
    }

    /** 上次登录快照（Redis JSON）：不保存 IP，仅保留属地与时间。 */
    public record LastLogin(String country, String province, String cityKey,
                            String displayName, String loginTime) {
    }
}
