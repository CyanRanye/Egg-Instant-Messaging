package com.im.pivot.handler;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.im.common.result.R;
import com.im.pivot.handler.GlobalExceptionHandler.UnauthorizedException;
import com.im.pivot.util.LogThrottle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 认证失败日志限流测试。
 *
 * <p>场景来自线上现象：登录页每打开一次就打一次 /refreshToken，业务侧就留一条
 * 「[认证失败] 缺少 refreshToken」。这里验证两件事——</p>
 * <ul>
 *   <li>quiet 标记的拒绝（匿名访客）只进 debug，不进 warn；</li>
 *   <li>非 quiet 的重复 401，在同一窗口内只输出一条 warn，其余被合并。</li>
 * </ul>
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private Logger logger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        LogThrottle.reset();
        logger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
        logger.setLevel(Level.DEBUG);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
        LogThrottle.reset();
    }

    private MockHttpServletRequest request() {
        return new MockHttpServletRequest("POST", "/api/auth/refreshToken");
    }

    private long count(Level level) {
        return appender.list.stream().filter(e -> e.getLevel() == level).count();
    }

    @Test
    void 匿名访客的缺少凭据只记debug() {
        for (int i = 0; i < 10; i++) {
            R<String> result = handler.handleUnauthorizedException(
                    new UnauthorizedException("缺少 refreshToken", true), request());
            assertEquals(R.UNAUTHORIZED, result.getCode());
        }

        assertEquals(0, count(Level.WARN), "匿名访客不应产生 warn 日志");
        assertEquals(10, count(Level.DEBUG), "每次请求仍应留下 debug 线索");
    }

    @Test
    void 持续刷401时同窗口只输出一条warn() {
        for (int i = 0; i < 50; i++) {
            R<String> result = handler.handleUnauthorizedException(
                    new UnauthorizedException("刷新令牌无效，请重新登录"), request());
            assertEquals(R.UNAUTHORIZED, result.getCode());
        }

        assertEquals(1, count(Level.WARN), "50 次失败应被压成 1 条 warn");
        String line = appender.list.stream()
                .filter(e -> e.getLevel() == Level.WARN)
                .findFirst()
                .map(ILoggingEvent::getFormattedMessage)
                .orElse("");
        assertTrue(line.contains("刷新令牌无效"), "日志应保留原因: " + line);
    }

    @Test
    void 需要人机验证的428同样被限流() {
        for (int i = 0; i < 20; i++) {
            R<String> result = handler.handleCaptchaRequiredException(
                    new GlobalExceptionHandler.CaptchaRequiredException("请先完成人机验证"), request());
            assertEquals(428, result.getCode());
        }

        assertEquals(1, count(Level.INFO), "20 次 428 应被压成 1 条 info");
    }

    @Test
    void 请求过于频繁的429同样被限流() {
        for (int i = 0; i < 20; i++) {
            R<String> result = handler.handleTooManyRequestsException(
                    new GlobalExceptionHandler.TooManyRequestsException("验证请求过于频繁"), request());
            assertEquals(R.TOO_MANY_REQUESTS, result.getCode());
        }

        assertEquals(1, count(Level.WARN), "20 次 429 应被压成 1 条 warn");
    }
}
