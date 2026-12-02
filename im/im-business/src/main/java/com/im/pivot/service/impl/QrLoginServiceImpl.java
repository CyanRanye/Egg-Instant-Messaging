package com.im.pivot.service.impl;

import com.im.common.result.R;
import com.im.pivot.client.AuthClient;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.service.EimTokenService;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.OnlineUserService;
import com.im.pivot.service.QrLoginService;
import com.im.pivot.util.TokenCookieUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 扫码登录（设备交接）实现。
 *
 * <p>核心不变量：<b>token 只在旧设备已下线之后才签发</b>。
 * 因此不存在 token 覆盖、不需要快照回滚，{@code userOnline} 也不会命中顶号分支。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QrLoginServiceImpl implements QrLoginService {

    /** 票据主键：im:qr:{ticketId}（Hash） */
    private static final String QR_PREFIX = "im:qr:";
    /** 票据处理锁，防止并发 poll 重复签发 */
    private static final String QR_LOCK_PREFIX = "im:qr:lock:";
    /** 槽位预留锁：授权后阻止旧设备被自动登录抢回 */
    private static final String HANDOVER_LOCK_PREFIX = "im:handover:lock:";
    /** 退出原因：供被交接的设备下次启动时展示准确文案 */
    private static final String LOGOUT_REASON_PREFIX = "im:logout:reason:";
    /** 建票限频 */
    private static final String CREATE_RATE_PREFIX = "im:qr:rate:";

    private static final String F_STATUS = "status";
    private static final String F_SECRET = "secret";
    private static final String F_UID = "uid";
    private static final String F_APP_DID = "appDid";
    private static final String F_PC_DID = "pcDid";
    private static final String F_CREATE_IP = "createIp";
    private static final String F_CREATE_UA = "createUa";
    private static final String F_CREATED_AT = "createdAt";
    private static final String F_AUTHORIZED_AT = "authorizedAt";
    private static final String F_ACCESS = "accessToken";
    private static final String F_REFRESH = "refreshToken";

    /** 票据基础有效期（扫码 + 确认的总窗口） */
    private static final long TICKET_TTL_SECONDS = 120;
    /** 授权后延长：留出旧设备登出 + PC 兑换的时间 */
    private static final long AUTHORIZED_TTL_SECONDS = 180;
    /** 已签发后保留，用于幂等重试 */
    private static final long ISSUED_TTL_SECONDS = 60;
    /** 授权后等待旧设备下线的上限，超时由服务端强制清理 */
    private static final long SWITCH_TIMEOUT_MS = 30_000;
    /** 建票限频：每 IP 每分钟 */
    private static final int CREATE_RATE_LIMIT = 10;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final RedisTemplate<String, Object> redisTemplate;
    private final OnlineUserService onlineUserService;
    private final EimTokenService eimTokenService;
    private final TokenCookieUtil tokenCookieUtil;
    private final NicknameService nicknameService;
    private final AuthClient authClient;

    @Value("${auth.internal-secret}")
    private String internalSecret;

    // ==================== 建票 ====================

    @Override
    public Map<String, Object> create(String clientIp, String userAgent) {
        checkCreateRate(clientIp);

        String ticketId = UUID.randomUUID().toString().replace("-", "");
        String pollSecret = randomSecret();
        String pcDeviceId = "qr-" + UUID.randomUUID();

        String key = ticketKey(ticketId);
        Map<String, String> fields = new HashMap<>();
        fields.put(F_STATUS, ST_CREATED);
        fields.put(F_SECRET, pollSecret);
        fields.put(F_PC_DID, pcDeviceId);
        fields.put(F_CREATE_IP, clientIp == null ? "" : clientIp);
        fields.put(F_CREATE_UA, summarizeUa(userAgent));
        fields.put(F_CREATED_AT, String.valueOf(System.currentTimeMillis()));
        redisTemplate.opsForHash().putAll(key, fields);
        redisTemplate.expire(key, TICKET_TTL_SECONDS, TimeUnit.SECONDS);

        Map<String, Object> result = new HashMap<>();
        result.put("ticketId", ticketId);
        result.put("pollSecret", pollSecret);
        result.put("deviceId", pcDeviceId);
        result.put("qrPayload", "eim://qr-login?t=" + ticketId);
        result.put("expireAt", System.currentTimeMillis() + TICKET_TTL_SECONDS * 1000);
        result.put("status", ST_CREATED);
        return result;
    }

    // ==================== PC 轮询 / 兑换 ====================

    @Override
    public Map<String, Object> poll(String ticketId, String pollSecret,
                                    HttpServletRequest request, HttpServletResponse response) {
        String key = ticketKey(ticketId);
        Map<Object, Object> raw = redisTemplate.opsForHash().entries(key);
        if (raw.isEmpty()) {
            return statusOnly(ST_EXPIRED, "二维码已过期，请刷新");
        }
        if (pollSecret == null || !pollSecret.equals(str(raw.get(F_SECRET)))) {
            throw new BusinessException("二维码校验失败，请刷新后重试");
        }

        String status = str(raw.get(F_STATUS));
        if (ST_ISSUED.equals(status)) {
            // 幂等：网络重试时返回同一份凭证，不重复签发
            return issuedPayload(raw);
        }
        if (ST_CANCELLED.equals(status)) {
            return statusOnly(ST_CANCELLED, "登录已取消");
        }
        if (ST_REJECTED.equals(status)) {
            return statusOnly(ST_REJECTED, "账号登录状态已变化，请重新扫码");
        }

        String uid = str(raw.get(F_UID));
        String appDid = str(raw.get(F_APP_DID));

        if (ST_CREATED.equals(status)) {
            return statusOnly(ST_CREATED, "等待手机扫码");
        }

        if (ST_SCANNED.equals(status)) {
            Map<String, Object> result = statusOnly(ST_SCANNED, "已扫码，请在手机上确认");
            result.put("appNickname", uid == null ? null : nicknameService.of(uid));
            result.put("createUa", str(raw.get(F_CREATE_UA)));
            return result;
        }

        // AUTHORIZED / SWITCHING：只在槽位真正腾空后签发
        if (ST_AUTHORIZED.equals(status) || ST_SWITCHING.equals(status)) {
            if (uid == null || appDid == null) {
                return statusOnly(ST_REJECTED, "二维码状态异常，请重新扫码");
            }

            String lockKey = QR_LOCK_PREFIX + ticketId;
            // 抢不到锁说明另一个轮询正在处理，本次直接返回当前状态
            if (!acquireLock(lockKey)) {
                return statusOnly(ST_SWITCHING, "手机端正在退出登录…");
            }
            try {
                String current = onlineUserService.getDeviceId(uid);
                if (current == null) {
                    // 槽位已空 —— 这正是「服务器确认旧设备下线」
                    return issueToken(key, ticketId, uid, str(raw.get(F_PC_DID)), request, response);
                }
                if (!current.equals(appDid)) {
                    // 账号被第三台设备占用：授权的设备已不是权威设备，必须中止
                    markStatus(key, ST_REJECTED, ISSUED_TTL_SECONDS);
                    log.warn("[扫码登录] 账号在线设备已变化，中止交接: uid={}, current={}, app={}", uid, current, appDid);
                    return statusOnly(ST_REJECTED, "账号登录状态已变化，请重新扫码");
                }

                long authorizedAt = parseLong(raw.get(F_AUTHORIZED_AT));
                if (System.currentTimeMillis() - authorizedAt > SWITCH_TIMEOUT_MS) {
                    // 旧设备迟迟未退出（多半是被系统冻结收不到响应）：服务端代为清理
                    log.info("[扫码登录] 等待旧设备下线超时，服务端强制清理: uid={}, appDid={}", uid, appDid);
                    forceRelease(uid);
                    return issueToken(key, ticketId, uid, str(raw.get(F_PC_DID)), request, response);
                }

                markStatus(key, ST_SWITCHING, AUTHORIZED_TTL_SECONDS);
                return statusOnly(ST_SWITCHING, "手机端正在退出登录…");
            } finally {
                releaseLock(lockKey);
            }
        }

        return statusOnly(status == null ? ST_EXPIRED : status, "请重试");
    }

    /**
     * 签发 token —— 只在 {@code user:online} 已清空时调用。
     *
     * <p>此时 {@code userOnline} 内部 {@code alreadyOnline=false}，
     * 不会进入顶号分支，所以这次登录在服务端看来就是一次普通首登。</p>
     */
    private Map<String, Object> issueToken(String key, String ticketId, String uid, String pcDeviceId,
                                           HttpServletRequest request, HttpServletResponse response) {
        Map<String, String> authRequest = new HashMap<>();
        authRequest.put("username", uid);
        R<Map<String, String>> loginResult = authClient.login(authRequest, internalSecret);
        Map<String, String> tokens = loginResult != null ? loginResult.getData() : null;
        if (tokens == null || tokens.get("accessToken") == null) {
            throw new BusinessException("登录凭证签发失败，请重试");
        }

        String access = tokens.get("accessToken");
        String refresh = tokens.get("refreshToken");
        eimTokenService.storeTokens(uid, access, refresh);
        boolean alreadyOnline = onlineUserService.userOnlineAfterHandover(uid, pcDeviceId);
        if (alreadyOnline) {
            // 极端兜底：签发前一刻又被别的设备占位，交接对象已被顶掉，记录以便排查
            log.warn("[扫码登录] 签发时槽位被重新占用，已按新设备接管: uid={}, pcDid={}", uid, pcDeviceId);
        }

        Map<String, String> issued = new HashMap<>();
        issued.put(F_ACCESS, access);
        issued.put(F_REFRESH, refresh == null ? "" : refresh);
        issued.put(F_STATUS, ST_ISSUED);
        redisTemplate.opsForHash().putAll(key, issued);
        redisTemplate.expire(key, ISSUED_TTL_SECONDS, TimeUnit.SECONDS);
        redisTemplate.delete(HANDOVER_LOCK_PREFIX + uid);

        tokenCookieUtil.setRefreshTokenCookie(response, request, refresh);

        log.info("[扫码登录] 交接完成并签发凭证: uid={}, pcDid={}", uid, pcDeviceId);

        Map<String, Object> result = new HashMap<>();
        result.put("status", ST_ISSUED);
        result.put("message", "登录成功");
        result.put("accessToken", access);
        result.put("deviceId", pcDeviceId);
        result.put("username", uid);
        result.put("refreshToken", refresh);
        return result;
    }

    // ==================== APP 扫码 / 授权 ====================

    @Override
    public Map<String, Object> scan(String ticketId, String username, String deviceId, String clientIp) {
        String key = ticketKey(ticketId);
        Map<Object, Object> raw = redisTemplate.opsForHash().entries(key);
        if (raw.isEmpty()) {
            throw new BusinessException("二维码已过期，请让电脑端刷新后重试");
        }

        String status = str(raw.get(F_STATUS));
        String boundUid = str(raw.get(F_UID));
        if (ST_SCANNED.equals(status) || ST_AUTHORIZED.equals(status)) {
            if (username.equals(boundUid)) {
                return scanPayload(raw);
            }
            throw new BusinessException("该二维码已被其他账号扫描");
        }
        if (!ST_CREATED.equals(status)) {
            throw new BusinessException("二维码已失效，请让电脑端刷新后重试");
        }

        Map<String, String> fields = new HashMap<>();
        fields.put(F_STATUS, ST_SCANNED);
        fields.put(F_UID, username);
        fields.put(F_APP_DID, deviceId == null ? "" : deviceId);
        redisTemplate.opsForHash().putAll(key, fields);
        redisTemplate.expire(key, TICKET_TTL_SECONDS, TimeUnit.SECONDS);

        log.info("[扫码登录] 票据已绑定账号: uid={}, ticket={}, ip={}", username, ticketId, clientIp);
        return scanPayload(redisTemplate.opsForHash().entries(key));
    }

    @Override
    public Map<String, Object> authorize(String ticketId, String username, String deviceId) {
        String key = ticketKey(ticketId);
        Map<Object, Object> raw = redisTemplate.opsForHash().entries(key);
        if (raw.isEmpty()) {
            throw new BusinessException("二维码已过期，请让电脑端刷新后重试");
        }

        String status = str(raw.get(F_STATUS));
        String boundUid = str(raw.get(F_UID));
        if (boundUid == null || !boundUid.equals(username)) {
            throw new BusinessException("请先扫描二维码后再确认");
        }
        if (ST_AUTHORIZED.equals(status) || ST_SWITCHING.equals(status) || ST_ISSUED.equals(status)) {
            return readyPayload();
        }
        if (!ST_SCANNED.equals(status)) {
            throw new BusinessException("二维码状态已变化，请重新扫码");
        }

        // 授权的设备必须仍是该账号的权威设备，否则登出会因「非权威」被跳过，槽位永远腾不空
        String current = onlineUserService.getDeviceId(username);
        if (current == null) {
            throw new BusinessException("当前登录状态已失效，请重新登录后再扫码");
        }
        if (deviceId != null && !deviceId.isBlank() && !deviceId.equals(current)) {
            throw new BusinessException("该设备已不是当前登录设备，请重新登录后再扫码");
        }

        String handoverKey = HANDOVER_LOCK_PREFIX + username;
        String existing = (String) redisTemplate.opsForValue().get(handoverKey);
        if (existing != null && !existing.equals(ticketId)) {
            throw new BusinessException("正在切换到其他设备，请稍候");
        }
        // 槽位预留：防止旧设备在交接过程中被自动登录抢回
        redisTemplate.opsForValue().set(handoverKey, ticketId, 60, TimeUnit.SECONDS);

        Map<String, String> fields = new HashMap<>();
        fields.put(F_STATUS, ST_AUTHORIZED);
        fields.put(F_APP_DID, current);
        fields.put(F_AUTHORIZED_AT, String.valueOf(System.currentTimeMillis()));
        redisTemplate.opsForHash().putAll(key, fields);
        redisTemplate.expire(key, AUTHORIZED_TTL_SECONDS, TimeUnit.SECONDS);

        log.info("[扫码登录] 用户已授权，等待旧设备下线: uid={}, ticket={}, appDid={}", username, ticketId, current);
        return readyPayload();
    }

    @Override
    public void cancel(String ticketId, String pollSecret) {
        String key = ticketKey(ticketId);
        Map<Object, Object> raw = redisTemplate.opsForHash().entries(key);
        if (raw.isEmpty()) {
            return;
        }
        if (pollSecret == null || !pollSecret.equals(str(raw.get(F_SECRET)))) {
            throw new BusinessException("二维码校验失败");
        }
        String status = str(raw.get(F_STATUS));
        if (ST_ISSUED.equals(status)) {
            // 已经完成交接，取消无意义（此刻 token 已归属新设备）
            return;
        }
        markStatus(key, ST_CANCELLED, ISSUED_TTL_SECONDS);
        String uid = str(raw.get(F_UID));
        if (uid != null) {
            String handoverKey = HANDOVER_LOCK_PREFIX + uid;
            if (ticketId.equals(redisTemplate.opsForValue().get(handoverKey))) {
                redisTemplate.delete(handoverKey);
            }
        }
    }

    // ==================== 内部工具 ====================

    /**
     * 强制清理旧设备：仅在「用户已授权但客户端未响应」时使用。
     *
     * <p>它与顶号的唯一区别是触发原因 —— 用户已经点过授权，语义上仍需下线。
     * 同时写入退出原因，供 APP 下次启动时展示准确文案。</p>
     */
    private void forceRelease(String uid) {
        try {
            eimTokenService.invalidate(uid);
            onlineUserService.userOffline(uid);
            SessionRegistry registry = SessionRegistry.get();
            if (registry != null) {
                registry.kickUser(uid, "已切换到电脑端");
            }
            redisTemplate.opsForValue().set(
                    LOGOUT_REASON_PREFIX + uid, "QR_HANDOVER", 30, TimeUnit.MINUTES);
        } catch (Exception e) {
            log.warn("[扫码登录] 强制清理旧设备失败: uid={}, error={}", uid, e.getMessage());
        }
    }

    private Map<String, Object> scanPayload(Map<Object, Object> raw) {
        String uid = str(raw.get(F_UID));
        Map<String, Object> result = new HashMap<>();
        result.put("status", ST_SCANNED);
        result.put("createUa", str(raw.get(F_CREATE_UA)));
        result.put("createIp", str(raw.get(F_CREATE_IP)));
        result.put("account", uid == null ? null : maskAccount(uid));
        result.put("message", "电脑端请求登录，确认后本机将退出登录");
        return result;
    }

    private Map<String, Object> readyPayload() {
        Map<String, Object> result = new HashMap<>();
        result.put("status", ST_AUTHORIZED);
        result.put("ready", true);
        result.put("message", "电脑端已就绪，本机即将退出登录");
        return result;
    }

    private Map<String, Object> issuedPayload(Map<Object, Object> raw) {
        Map<String, Object> result = new HashMap<>();
        result.put("status", ST_ISSUED);
        result.put("message", "登录成功");
        result.put("accessToken", str(raw.get(F_ACCESS)));
        result.put("refreshToken", str(raw.get(F_REFRESH)));
        result.put("deviceId", str(raw.get(F_PC_DID)));
        result.put("username", str(raw.get(F_UID)));
        return result;
    }

    private Map<String, Object> statusOnly(String status, String message) {
        Map<String, Object> result = new HashMap<>();
        result.put("status", status);
        result.put("message", message);
        return result;
    }

    private void markStatus(String key, String status, long ttlSeconds) {
        redisTemplate.opsForHash().put(key, F_STATUS, status);
        redisTemplate.expire(key, ttlSeconds, TimeUnit.SECONDS);
    }

    private boolean acquireLock(String lockKey) {
        Boolean ok = redisTemplate.opsForValue().setIfAbsent(lockKey, "1", 3, TimeUnit.SECONDS);
        return Boolean.TRUE.equals(ok);
    }

    private void releaseLock(String lockKey) {
        redisTemplate.delete(lockKey);
    }

    private void checkCreateRate(String ip) {
        if (ip == null || ip.isBlank()) {
            return;
        }
        String key = CREATE_RATE_PREFIX + ip;
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redisTemplate.expire(key, 60, TimeUnit.SECONDS);
        }
        if (count != null && count > CREATE_RATE_LIMIT) {
            throw new BusinessException("操作过于频繁，请稍后再试");
        }
    }

    private static String ticketKey(String ticketId) {
        return QR_PREFIX + ticketId;
    }

    private static String randomSecret() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String str(Object value) {
        return value == null ? null : value.toString();
    }

    private static long parseLong(Object value) {
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /** 账号脱敏：仅用于 APP 侧确认「是不是要登录这个账号」。 */
    private static String maskAccount(String uid) {
        if (uid == null || uid.length() <= 2) {
            return uid;
        }
        if (uid.length() <= 5) {
            return uid.charAt(0) + "***" + uid.charAt(uid.length() - 1);
        }
        return uid.substring(0, 2) + "***" + uid.substring(uid.length() - 2);
    }

    /** 把 UA 压成一句人话，展示在二维码下方让用户判断是不是自己的电脑。 */
    private static String summarizeUa(String ua) {
        if (ua == null || ua.isBlank()) {
            return "未知设备";
        }
        String os = "";
        if (ua.contains("Windows")) {
            os = "Windows";
        } else if (ua.contains("Mac OS") || ua.contains("Macintosh")) {
            os = "macOS";
        } else if (ua.contains("Android")) {
            os = "Android";
        } else if (ua.contains("iPhone") || ua.contains("iPad")) {
            os = "iOS";
        } else if (ua.contains("Linux")) {
            os = "Linux";
        }

        // 自有客户端优先：Electron 的 UA 同样包含 Chrome/，放在浏览器分支之后
        // 永远不会命中，扫码确认页就会把电脑端写成 "Windows · Chrome"。
        if (ua.contains("EIMPC") || ua.contains("Electron")) {
            return os.isEmpty() ? "EIM PC 客户端" : "EIM PC 客户端（" + os + "）";
        }
        if (ua.contains("Dart/")) {
            return os.isEmpty() ? "EIM 手机客户端" : "EIM 手机客户端（" + os + "）";
        }

        String browser = "";
        if (ua.contains("Edg/")) {
            browser = "Edge";
        } else if (ua.contains("Chrome/")) {
            browser = "Chrome";
        } else if (ua.contains("Firefox/")) {
            browser = "Firefox";
        } else if (ua.contains("Safari/")) {
            browser = "Safari";
        }

        if (os.isEmpty() && browser.isEmpty()) {
            return "未知设备";
        }
        if (os.isEmpty()) {
            return browser;
        }
        if (browser.isEmpty()) {
            return os;
        }
        return os + " · " + browser;
    }
}
