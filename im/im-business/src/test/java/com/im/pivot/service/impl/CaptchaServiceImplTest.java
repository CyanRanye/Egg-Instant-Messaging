package com.im.pivot.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.CaptchaProperties;
import com.im.pivot.dto.CaptchaChallengeResponse;
import com.im.pivot.dto.CaptchaStatusResponse;
import com.im.pivot.dto.CaptchaVerifyRequest;
import com.im.pivot.dto.CaptchaVerifyResponse;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.CaptchaRequiredException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 滑动验证签发/校验逻辑（离线单测，用内存 Map 代替 Redis）。
 *
 * <p>覆盖：挑战一次性、位移容差、耗时门槛、凭证绑定设备、凭证可吊销。</p>
 */
class CaptchaServiceImplTest {

    private static final String DEVICE = "device-abc";

    private final Map<String, Object> store = new HashMap<>();
    private CaptchaServiceImpl service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        ValueOperations<String, Object> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);

        // set(...) 是 void 方法，只能用 doAnswer 打桩
        doAnswer(inv -> {
            store.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(ops).set(anyString(), any(), any(Duration.class));
        when(ops.get(anyString())).thenAnswer(inv -> store.get(inv.getArgument(0)));
        // 挑战用 GETDEL 原子取出并删除（Redis 6.2+），这里用 remove 模拟「取走即消失」
        when(ops.getAndDelete(anyString())).thenAnswer(inv -> store.remove(inv.getArgument(0)));
        when(ops.increment(anyString())).thenReturn(1L);
        when(redis.expire(anyString(), any(Duration.class))).thenReturn(true);

        // 未注入 jwt.secret-key（单元测试环境），走内置派生盐分支
        service = new CaptchaServiceImpl(redis, new ObjectMapper(), new CaptchaProperties());
    }

    /** 走完整 happy path，返回签发的 token */
    private String passThroughChallenge() {
        CaptchaChallengeResponse challenge = service.createChallenge(DEVICE, "127.0.0.1");
        CaptchaVerifyResponse pass = service.verify(request(challenge.getChallengeId(), challenge.getTargetX(), 200L));
        assertNotNull(pass.getToken());
        return pass.getToken();
    }

    private CaptchaVerifyRequest request(String challengeId, int offsetX, long duration) {
        CaptchaVerifyRequest req = new CaptchaVerifyRequest();
        req.setChallengeId(challengeId);
        req.setOffsetX(offsetX);
        req.setDuration(duration);
        req.setDeviceId(DEVICE);
        return req;
    }

    @Test
    void challenge坐标落在合法区间且写入缓存() {
        CaptchaChallengeResponse challenge = service.createChallenge(DEVICE, "127.0.0.1");

        assertNotNull(challenge.getChallengeId());
        assertTrue(challenge.getTargetX() >= 72 && challenge.getTargetX() <= 234, "targetX 越界: " + challenge.getTargetX());
        assertTrue(challenge.getTargetY() >= 24 && challenge.getTargetY() <= 99, "targetY 越界: " + challenge.getTargetY());
        assertEquals(120, challenge.getExpiresIn());
        assertEquals(Duration.ofDays(7).toSeconds(), challenge.getPassTtlSeconds());
        assertTrue(store.containsKey("captcha:challenge:" + challenge.getChallengeId()));
    }

    @Test
    void 位移在容差内即通过并签发凭证() {
        CaptchaChallengeResponse challenge = service.createChallenge(DEVICE, "127.0.0.1");

        CaptchaVerifyResponse pass = service.verify(request(challenge.getChallengeId(), challenge.getTargetX() + 5, 150L));

        assertNotNull(pass.getToken());
        assertTrue(pass.getExpiresAt() > System.currentTimeMillis());
        // 凭证按 nonce 写入白名单（key 是 captcha:pass:{nonce}，不直接等于 token）
        assertTrue(store.keySet().stream().anyMatch(k -> k.startsWith("captcha:pass:")));
    }

    @Test
    void 位移超出容差被拒绝() {
        CaptchaChallengeResponse challenge = service.createChallenge(DEVICE, "127.0.0.1");

        assertThrows(BusinessException.class,
                () -> service.verify(request(challenge.getChallengeId(), challenge.getTargetX() + 40, 200L)));
    }

    @Test
    void 拖动过快被判定为脚本() {
        CaptchaChallengeResponse challenge = service.createChallenge(DEVICE, "127.0.0.1");

        assertThrows(BusinessException.class,
                () -> service.verify(request(challenge.getChallengeId(), challenge.getTargetX(), 10L)));
    }

    @Test
    void 挑战只能用一次() {
        CaptchaChallengeResponse challenge = service.createChallenge(DEVICE, "127.0.0.1");
        service.verify(request(challenge.getChallengeId(), challenge.getTargetX(), 200L));

        // GETDEL 已把 key 取走，第二次提交必须失败
        assertThrows(BusinessException.class,
                () -> service.verify(request(challenge.getChallengeId(), challenge.getTargetX(), 200L)));
    }

    @Test
    void 凭证绑定设备且可在服务端吊销() {
        String token = passThroughChallenge();

        // 绑定设备一致 → 放行
        assertDoesNotThrow(() -> service.requirePass(token, DEVICE));
        // 换设备 → 拒绝
        assertThrows(CaptchaRequiredException.class, () -> service.requirePass(token, "another-device"));
        // 查状态：有效
        CaptchaStatusResponse status = service.status(token, DEVICE);
        assertTrue(status.isValid());
        assertTrue(status.getRemainSeconds() > 0);

        // 吊销：删掉 Redis 白名单后，签名依旧有效但凭证失效
        store.keySet().removeIf(k -> k.startsWith("captcha:pass:"));
        assertThrows(CaptchaRequiredException.class, () -> service.requirePass(token, DEVICE));
    }

    @Test
    void 伪造凭证被拒绝() {
        String token = passThroughChallenge();
        // 改掉签名最后一个字符，签名即不匹配
        String tampered = token.substring(0, token.length() - 1) + (token.endsWith("A") ? "B" : "A");

        assertThrows(CaptchaRequiredException.class, () -> service.requirePass(tampered, DEVICE));
    }

    @Test
    void 关闭开关后不再强制校验() {
        CaptchaProperties props = new CaptchaProperties();
        props.setEnabled(false);
        @SuppressWarnings("unchecked")
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        CaptchaServiceImpl disabled = new CaptchaServiceImpl(redis, new ObjectMapper(), props);

        assertDoesNotThrow(() -> disabled.requirePass(null, DEVICE));
    }
}
