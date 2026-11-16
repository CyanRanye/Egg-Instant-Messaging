package com.im.pivot.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.CaptchaProperties;
import com.im.pivot.dto.CaptchaChallengeResponse;
import com.im.pivot.dto.CaptchaStatusResponse;
import com.im.pivot.dto.CaptchaVerifyRequest;
import com.im.pivot.dto.CaptchaVerifyResponse;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.CaptchaRequiredException;
import com.im.pivot.handler.GlobalExceptionHandler.ServerErrorException;
import com.im.pivot.handler.GlobalExceptionHandler.TooManyRequestsException;
import com.im.pivot.service.CaptchaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 滑动验证服务实现
 *
 * <p>签发流程：</p>
 * <ol>
 *   <li>challenge：服务端随机生成缺口坐标，写入 {@code captcha:challenge:{id}}（短 TTL）；</li>
 *   <li>verify：原子取出挑战（{@code GETDEL} 保证一次性），比对位移、耗时、设备，通过后签发凭证；</li>
 *   <li>凭证：HMAC-SHA256 签名串（含设备与过期时间）+ Redis 白名单，既能防伪造又能主动吊销；</li>
 *   <li>登录：{@link #requirePass} 校验凭证，失败返回 428，未通过则拒绝登录。</li>
 * </ol>
 *
 * <p>Redis 故障时不把人机验证变成登录单点故障：写侧报错由调用方提示重试，
 * 读侧（登录校验）降级放行并记录告警。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CaptchaServiceImpl implements CaptchaService {

    private static final String CHALLENGE_KEY_PREFIX = "captcha:challenge:";
    private static final String PASS_KEY_PREFIX = "captcha:pass:";
    private static final String RATE_KEY_PREFIX = "captcha:rate:";
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    /** 配置缺失时兜底用的派生盐，仅适用于开发环境 */
    private static final String DEFAULT_KEY_SALT = "eim-captcha-pass:cyan";

    /**
     * 以下取值必须与前端 SlideCaptcha.vue 的 W / H / L 常量保持一致，
     * 否则前端绘制出的缺口与服务端记录的坐标会错位。
     */
    private static final int CANVAS_WIDTH = 300;
    private static final int CANVAS_HEIGHT = 160;
    private static final int TILE_SIZE = 42;
    /** 缺口左边界下限：留出拼图块左侧主体，避免一上来就在终点 */
    private static final int MIN_X = TILE_SIZE + 30;
    private static final int MAX_X = CANVAS_WIDTH - TILE_SIZE - 24;
    private static final int MIN_Y = 24;
    private static final int MAX_Y = CANVAS_HEIGHT - TILE_SIZE - 11 - 8;

    private final RedisTemplate<String, Object> redisTemplate;
    private final ObjectMapper objectMapper;
    /** 阈值、有效期、密钥全部来自 Nacos 的 im.captcha，支持运行期热更新 */
    private final CaptchaProperties properties;

    /**
     * 只作兜底：未单独配置 im.captcha.secret-key 时，从这把密钥派生滑动验证专用子密钥。
     * 用 {@code ${jwt.secret-key:}} 的默认值语法，jwt 缺失也不至于让服务起不来。
     */
    @Value("${jwt.secret-key:}")
    private String jwtSecret;

    private final SecureRandom random = new SecureRandom();

    /** 派生后的 HMAC 密钥及其来源串；来源串变化（Nacos 改了密钥）时重算 */
    private volatile byte[] hmacKey;
    private volatile String hmacKeySource;

    /**
     * 取当前生效的 HMAC 密钥。
     *
     * <p>原来在 {@code @PostConstruct} 里只算一次，配置中心改密钥不会生效；
     * 这里按「密钥来源串」惰性重算：正常路径命中缓存，不额外派生，
     * 密钥变了则下一跳自动切换（代价是所有已签发凭证失效，属于换密钥的预期行为）。</p>
     */
    private byte[] currentHmacKey() {
        String source = resolveKeySource();
        byte[] cached = hmacKey;
        if (cached != null && source.equals(hmacKeySource)) {
            return cached;
        }
        synchronized (this) {
            if (hmacKey == null || !source.equals(hmacKeySource)) {
                hmacKey = deriveKey(source);
                hmacKeySource = source;
            }
            return hmacKey;
        }
    }

    /** 密钥来源优先级：im.captcha.secret-key > jwt.secret-key > 空（退化为派生盐） */
    private String resolveKeySource() {
        String dedicated = properties.getSecretKey();
        if (dedicated != null && !dedicated.isBlank()) {
            return dedicated.trim();
        }
        return jwtSecret == null ? "" : jwtSecret.trim();
    }

    private byte[] deriveKey(String source) {
        String salt = properties.getKeySalt();
        if (salt == null || salt.isBlank()) {
            log.warn("[滑动验证] im.captcha.key-salt 为空，改用内置派生盐，生产环境请显式配置");
            salt = DEFAULT_KEY_SALT;
        }
        if (source.isEmpty()) {
            log.warn("[滑动验证] 未配置 im.captcha.secret-key / jwt.secret-key，改用内置派生盐作为密钥，仅适用于开发环境");
            return salt.getBytes(StandardCharsets.UTF_8);
        }
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(source.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] key = mac.doFinal(salt.getBytes(StandardCharsets.UTF_8));
            log.info("[滑动验证] 签名密钥已就绪（来源: {}）", properties.getSecretKey() != null
                    && !properties.getSecretKey().isBlank() ? "im.captcha.secret-key" : "jwt.secret-key 派生");
            return key;
        } catch (Exception e) {
            throw new IllegalStateException("滑动验证密钥初始化失败", e);
        }
    }

    @Override
    public CaptchaChallengeResponse createChallenge(String deviceId, String clientIp) {
        checkRate(clientIp);

        int targetX = MIN_X + random.nextInt(MAX_X - MIN_X + 1);
        int targetY = MIN_Y + random.nextInt(MAX_Y - MIN_Y + 1);
        String challengeId = UUID.randomUUID().toString().replace("-", "");
        long ttlSeconds = Math.max(10, properties.getChallengeTtlSeconds());

        Map<String, Object> payload = new HashMap<>();
        payload.put("targetX", targetX);
        payload.put("targetY", targetY);
        payload.put("deviceId", deviceId == null ? "" : deviceId);

        try {
            redisTemplate.opsForValue().set(CHALLENGE_KEY_PREFIX + challengeId, payload,
                    Duration.ofSeconds(ttlSeconds));
        } catch (Exception e) {
            log.error("[滑动验证] 写入挑战失败: {}", errorChain(e), e);
            throw new ServerErrorException("验证服务暂不可用，请稍后重试", e);
        }

        CaptchaChallengeResponse response = new CaptchaChallengeResponse();
        response.setChallengeId(challengeId);
        response.setTargetX(targetX);
        response.setTargetY(targetY);
        response.setExpiresIn(ttlSeconds);
        response.setPassTtlSeconds(passTtl().toSeconds());
        return response;
    }

    @Override
    public CaptchaVerifyResponse verify(CaptchaVerifyRequest request) {
        if (request == null || request.getChallengeId() == null || request.getChallengeId().isBlank()
                || request.getOffsetX() == null) {
            throw new BusinessException("验证参数不完整");
        }

        Object raw;
        try {
            // GETDEL：无论校验是否通过，挑战都只能用一次（要求 Redis >= 6.2）
            raw = takeChallenge(request.getChallengeId());
        } catch (Exception e) {
            log.error("[滑动验证] 读取挑战失败: {}", errorChain(e), e);
            throw new ServerErrorException("验证服务暂不可用，请稍后重试", e);
        }
        if (!(raw instanceof Map<?, ?> challenge)) {
            throw new BusinessException("验证已过期，请刷新后重试");
        }

        String deviceId = request.getDeviceId() == null ? "" : request.getDeviceId();
        String boundDevice = String.valueOf(challenge.get("deviceId"));
        if (!boundDevice.isEmpty() && !deviceId.isEmpty() && !boundDevice.equals(deviceId)) {
            throw new BusinessException("设备信息不一致，请刷新后重试");
        }

        Object targetValue = challenge.get("targetX");
        if (!(targetValue instanceof Number target)) {
            throw new BusinessException("验证已过期，请刷新后重试");
        }
        if (Math.abs(request.getOffsetX() - target.intValue()) > Math.max(1, properties.getTolerancePx())) {
            throw new BusinessException("拼图位置不正确，请重试");
        }

        Long duration = request.getDuration();
        if (duration == null || duration < properties.getMinDurationMs()) {
            throw new BusinessException("操作过快，请重新拖动");
        }

        return issuePass(deviceId.isEmpty() ? boundDevice : deviceId);
    }

    @Override
    public CaptchaStatusResponse status(String token, String deviceId) {
        CaptchaStatusResponse response = new CaptchaStatusResponse();
        response.setValid(false);

        Map<String, Object> payload = parseToken(token);
        if (payload == null) {
            return response;
        }
        String boundDevice = String.valueOf(payload.getOrDefault("d", ""));
        String currentDevice = deviceId == null ? "" : deviceId;
        if (!boundDevice.isEmpty() && !currentDevice.isEmpty() && !boundDevice.equals(currentDevice)) {
            return response;
        }

        String nonce = String.valueOf(payload.getOrDefault("n", ""));
        if (!isPassAlive(nonce, boundDevice)) {
            return response;
        }

        long expiresAt = ((Number) payload.get("e")).longValue();
        response.setValid(true);
        response.setExpiresAt(expiresAt);
        response.setRemainSeconds(Math.max(0, (expiresAt - System.currentTimeMillis()) / 1000));
        return response;
    }

    @Override
    public void requirePass(String token, String deviceId) {
        if (!properties.isEnabled()) {
            return;
        }
        String currentDevice = deviceId == null ? "" : deviceId;

        Map<String, Object> payload = parseToken(token);
        if (payload == null) {
            throw new CaptchaRequiredException("请先完成滑动验证");
        }

        String boundDevice = String.valueOf(payload.getOrDefault("d", ""));
        if (!boundDevice.isEmpty() && !currentDevice.isEmpty() && !boundDevice.equals(currentDevice)) {
            throw new CaptchaRequiredException("设备信息已变更，请重新完成滑动验证");
        }

        String nonce = String.valueOf(payload.getOrDefault("n", ""));
        Object cached;
        try {
            cached = redisTemplate.opsForValue().get(PASS_KEY_PREFIX + nonce);
        } catch (Exception e) {
            // Redis 故障时放行：登录本身已依赖 Redis，不应让人机验证额外放大故障面
            log.warn("[滑动验证] 凭证校验无法访问 Redis，本次放行: {}", e.getMessage());
            return;
        }
        if (cached == null) {
            throw new CaptchaRequiredException("滑动验证已失效，请重新验证");
        }
        if (!boundDevice.isEmpty() && !String.valueOf(cached).equals(boundDevice)) {
            throw new CaptchaRequiredException("滑动验证已失效，请重新验证");
        }
    }

    @Override
    public CaptchaVerifyResponse renewPass(String token, String deviceId) {
        if (!properties.isEnabled()) {
            return null;
        }
        Map<String, Object> payload = parseToken(token);
        if (payload == null) {
            return null;
        }
        String boundDevice = String.valueOf(payload.getOrDefault("d", ""));
        String currentDevice = deviceId == null ? "" : deviceId;
        if (!boundDevice.isEmpty() && !currentDevice.isEmpty() && !boundDevice.equals(currentDevice)) {
            return null;
        }

        String nonce = String.valueOf(payload.getOrDefault("n", ""));
        if (!isPassAlive(nonce, boundDevice)) {
            return null;
        }

        long expiresAt = System.currentTimeMillis() + passTtl().toMillis();
        try {
            // 复用 nonce：Redis 键不变，只延长有效期，旧凭证到期后自然失效
            redisTemplate.opsForValue().set(PASS_KEY_PREFIX + nonce, boundDevice, passTtl());
        } catch (Exception e) {
            log.warn("[滑动验证] 凭证续期失败: {}", e.getMessage());
            return null;
        }
        return passResponse(buildToken(boundDevice, expiresAt, nonce), expiresAt);
    }

    // ==================== 内部实现 ====================

    private CaptchaVerifyResponse issuePass(String deviceId) {
        long expiresAt = System.currentTimeMillis() + passTtl().toMillis();
        String nonce = randomNonce();
        String token = buildToken(deviceId, expiresAt, nonce);

        try {
            redisTemplate.opsForValue().set(PASS_KEY_PREFIX + nonce, deviceId, passTtl());
        } catch (Exception e) {
            log.error("[滑动验证] 签发凭证失败: {}", errorChain(e), e);
            throw new ServerErrorException("验证服务暂不可用，请稍后重试", e);
        }

        return passResponse(token, expiresAt);
    }

    private CaptchaVerifyResponse passResponse(String token, long expiresAt) {
        CaptchaVerifyResponse response = new CaptchaVerifyResponse();
        response.setToken(token);
        response.setExpiresAt(expiresAt);
        response.setExpiresIn(passTtl().toSeconds());
        return response;
    }

    /** 原子取走挑战（GETDEL）：键不存在（已过期 / 已用过）返回 null */
    private Object takeChallenge(String challengeId) {
        return redisTemplate.opsForValue().getAndDelete(CHALLENGE_KEY_PREFIX + challengeId);
    }

    /** 凭证是否仍在服务端白名单内（存在即有效，可被主动删除以吊销） */
    private boolean isPassAlive(String nonce, String boundDevice) {
        if (nonce.isEmpty()) {
            return false;
        }
        try {
            Object cached = redisTemplate.opsForValue().get(PASS_KEY_PREFIX + nonce);
            if (cached == null) {
                return false;
            }
            return boundDevice.isEmpty() || boundDevice.equals(String.valueOf(cached));
        } catch (Exception e) {
            log.warn("[滑动验证] 凭证状态查询失败: {}", e.getMessage());
            return false;
        }
    }

    private Duration passTtl() {
        return Duration.ofDays(Math.max(1, properties.getPassTtlDays()));
    }

    private String randomNonce() {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** token = base64url(payload).签名；payload 内含设备、过期时间与 nonce */
    private String buildToken(String deviceId, long expiresAt, String nonce) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("d", deviceId);
        payload.put("e", expiresAt);
        payload.put("n", nonce);

        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new ServerErrorException("签发凭证失败", e);
        }
        String body = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(json.getBytes(StandardCharsets.UTF_8));
        return body + "." + hmac(body);
    }

    /**
     * 验签并解析凭证
     *
     * @return 有效时返回 payload；签名不符或已过期返回 null
     */
    private Map<String, Object> parseToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        int dot = token.lastIndexOf('.');
        if (dot <= 0 || dot == token.length() - 1) {
            return null;
        }
        String body = token.substring(0, dot);
        String signature = token.substring(dot + 1);

        byte[] expected = hmac(body).getBytes(StandardCharsets.UTF_8);
        byte[] actual = signature.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, actual)) {
            return null;
        }

        Map<String, Object> payload;
        try {
            byte[] json = Base64.getUrlDecoder().decode(body);
            payload = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return null;
        }

        Object exp = payload.get("e");
        if (!(exp instanceof Number expiresAt) || expiresAt.longValue() <= System.currentTimeMillis()) {
            return null;
        }
        return payload;
    }

    private String hmac(String data) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(currentHmacKey(), HMAC_ALGORITHM));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new ServerErrorException("凭证签名失败", e);
        }
    }

    /** 单 IP 每分钟签发上限，防止被刷挑战拖垮 Redis */
    private void checkRate(String clientIp) {
        int limit = properties.getMaxChallengesPerMinute();
        if (limit <= 0) {
            return;
        }
        String window = String.valueOf(System.currentTimeMillis() / 60_000L);
        String key = RATE_KEY_PREFIX + (clientIp == null || clientIp.isBlank() ? "unknown" : clientIp) + ":" + window;
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redisTemplate.expire(key, Duration.ofSeconds(90));
            }
            if (count != null && count > limit) {
                throw new TooManyRequestsException("验证请求过于频繁，请稍后再试");
            }
        } catch (TooManyRequestsException e) {
            throw e;
        } catch (Exception e) {
            log.warn("[滑动验证] 限流检查失败，跳过本次限流: {}", e.getMessage());
        }
    }

    /**
     * 把异常链拼成一行，便于日志一眼看到根因。
     *
     * <p>{@code e.getMessage()} 对 Lettuce 抛出的异常只有「Error in execution」这类外层文案，
     * 真正的根因（例如 {@code ERR unknown command 'XXX'}）藏在 cause 里——只打 message 会把线索丢掉。</p>
     */
    private static String errorChain(Throwable error) {
        StringBuilder chain = new StringBuilder();
        Throwable current = error;
        int depth = 0;
        while (current != null && depth++ < 5) {
            if (chain.length() > 0) {
                chain.append(" <- ");
            }
            chain.append(current.getClass().getSimpleName()).append(": ").append(current.getMessage());
            current = current.getCause();
        }
        return chain.toString();
    }
}
