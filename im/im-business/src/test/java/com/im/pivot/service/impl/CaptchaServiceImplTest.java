package com.im.pivot.service.impl;

import com.im.pivot.config.CaptchaProperties;
import com.im.pivot.dto.CaptchaImageResponse;
import com.im.pivot.handler.GlobalExceptionHandler.CaptchaRequiredException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.Base64;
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

class CaptchaServiceImplTest {

    private final Map<String, Object> store = new HashMap<>();
    private CaptchaServiceImpl service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        ValueOperations<String, Object> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);

        doAnswer(inv -> {
            store.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(ops).set(anyString(), any(), any(Duration.class));
        when(ops.getAndDelete(anyString())).thenAnswer(inv -> store.remove(inv.getArgument(0)));
        when(ops.increment(anyString())).thenReturn(1L);
        when(redis.expire(anyString(), any(Duration.class))).thenReturn(true);

        service = new CaptchaServiceImpl(redis, new CaptchaProperties());
    }

    private String readAnswer(String captchaId) {
        return (String) store.get("captcha:image:" + captchaId);
    }

    @Test
    void 出图返回标识与base64图片并写入缓存() {
        CaptchaImageResponse image = service.createImage("127.0.0.1");

        assertNotNull(image.getCaptchaId());
        assertEquals(120, image.getTtlSeconds());
        assertTrue(image.getImage().length() > 100, "图片 base64 不应为空");
        assertTrue(Base64.getDecoder().decode(image.getImage()).length > 100);
        assertNotNull(readAnswer(image.getCaptchaId()));
        assertEquals(4, readAnswer(image.getCaptchaId()).length());
    }

    @Test
    void 答案忽略大小写且一次性消费() {
        String id = service.createImage("127.0.0.1").getCaptchaId();
        String answer = readAnswer(id);

        assertDoesNotThrow(() -> service.validate(id, answer.toLowerCase()));
        // GETDEL：第二次提交必须失败
        assertThrows(CaptchaRequiredException.class, () -> service.validate(id, answer));
    }

    @Test
    void 答案错误会被拒绝且同样消费() {
        String id = service.createImage("127.0.0.1").getCaptchaId();
        String answer = readAnswer(id);
        String wrong = answer.equals("AAAA") ? "BBBB" : "AAAA";

        assertThrows(CaptchaRequiredException.class, () -> service.validate(id, wrong));
        assertThrows(CaptchaRequiredException.class, () -> service.validate(id, answer));
    }

    @Test
    void 未填写或过期标识被拒绝() {
        assertThrows(CaptchaRequiredException.class, () -> service.validate("", "ABCD"));
        assertThrows(CaptchaRequiredException.class, () -> service.validate("no-such-id", "ABCD"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void 关闭开关后登录不再强制校验() {
        CaptchaProperties props = new CaptchaProperties();
        props.setEnabled(false);
        CaptchaServiceImpl disabled = new CaptchaServiceImpl(mock(RedisTemplate.class), props);

        assertDoesNotThrow(() -> disabled.validate(null, null));
    }
}
