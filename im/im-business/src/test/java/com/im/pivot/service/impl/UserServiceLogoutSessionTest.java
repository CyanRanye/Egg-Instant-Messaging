package com.im.pivot.service.impl;

import com.im.pivot.client.AuthClient;
import com.im.pivot.monitor.SessionRegistry;
import com.im.pivot.repository.AdminAccountRepository;
import com.im.pivot.repository.UserContactRepository;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.CaptchaService;
import com.im.pivot.service.DndService;
import com.im.pivot.service.EimTokenService;
import com.im.pivot.service.HeartbeatService;
import com.im.pivot.service.IpRegionService;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.OnlineUserService;
import com.im.pivot.util.TokenCookieUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.web.socket.WebSocketSession;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 登出行为：必须同时关闭该账号已建立的 WebSocket，保证登录页 0 连接。
 *
 * <p>覆盖 {@code UserServiceImpl#logout} 的真实调用链（不再只测 SessionRegistry 单元）。</p>
 */
class UserServiceLogoutSessionTest {

    private static final String CHANNEL = "/wss/chat";
    private static final String ME = "alice";
    private static final String DEVICE = "dev-1";

    private final UserRepository userRepository = mock(UserRepository.class);
    private final UserContactRepository userContactRepository = mock(UserContactRepository.class);
    private final OnlineUserService onlineUserService = mock(OnlineUserService.class);
    private final EimTokenService eimTokenService = mock(EimTokenService.class);
    private final TokenCookieUtil tokenCookieUtil = mock(TokenCookieUtil.class);
    private final RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
    private UserServiceImpl service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        service = new UserServiceImpl(
                userRepository,
                mock(AdminAccountRepository.class),
                userContactRepository,
                mock(AuthClient.class),
                onlineUserService,
                eimTokenService,
                mock(NicknameService.class),
                redisTemplate,
                mock(CaptchaService.class),
                mock(HeartbeatService.class),
                mock(DndService.class),
                mock(IpRegionService.class),
                tokenCookieUtil);
    }

    @Test
    void logoutClosesAllWebSocketsOfTheAccount() throws Exception {
        // 新建 Registry 会写入静态 instance，保证 logout 调用到同一个实例
        SessionRegistry registry = new SessionRegistry();
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("s1");
        when(session.isOpen()).thenReturn(true);
        when(session.getAttributes()).thenReturn(Map.of("username", ME));
        registry.register(CHANNEL, session);

        when(onlineUserService.getDeviceId(ME)).thenReturn(DEVICE);

        service.logout(ME, DEVICE, mock(HttpServletRequest.class), mock(HttpServletResponse.class));

        verify(onlineUserService).userOffline(ME);
        verify(eimTokenService).invalidate(ME);
        verify(session).close(any());
        assertEquals(0, registry.report().get("total"), "登出后监控必须归零");
    }
}
