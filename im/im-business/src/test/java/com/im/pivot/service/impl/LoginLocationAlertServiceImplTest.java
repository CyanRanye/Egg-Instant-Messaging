package com.im.pivot.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.entity.User;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.util.IpRegionUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 异地登录检测逻辑测试：首次登录、同城、跨市、无邮箱、额度耗尽等场景。
 */
class LoginLocationAlertServiceImplTest {

    private static final String USERNAME = "cyanranye";
    private static final String BASELINE_KEY = "user:lastlogin:" + USERNAME;

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private UserRepository userRepository;
    private IpRegionUtil ipRegionUtil;
    private LoginAlertMailService mailService;
    private ObjectMapper objectMapper;
    private LoginLocationAlertServiceImpl service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        this.redisTemplate = redisTemplate;
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        userRepository = mock(UserRepository.class);
        ipRegionUtil = mock(IpRegionUtil.class);
        mailService = mock(LoginAlertMailService.class);
        objectMapper = new ObjectMapper();
        service = new LoginLocationAlertServiceImpl(redisTemplate, userRepository,
                ipRegionUtil, mailService, objectMapper);

        User user = new User();
        user.setUsername(USERNAME);
        user.setNickname("cyan");
        user.setEmail("cyan@example.com");
        when(userRepository.findByUsername(USERNAME)).thenReturn(Optional.of(user));
    }

    @Test
    void firstLoginOnlyRecordsBaseline() {
        when(ipRegionUtil.resolve("116.252.0.1")).thenReturn(nanning());
        when(valueOperations.get(BASELINE_KEY)).thenReturn(null);

        Map<String, Object> result = service.checkAfterLogin(USERNAME, "116.252.0.1", userAgent());

        assertFalse((Boolean) result.get("changed"));
        verify(mailService, never()).sendAlert(any(), any(), any(), any(), any(), any(), any());
        verify(valueOperations).set(eq(BASELINE_KEY), anyString(), eq(Duration.ofDays(5)));
    }

    @Test
    void sameCityDoesNotAlert() throws Exception {
        when(valueOperations.get(BASELINE_KEY)).thenReturn(json(nanning()));
        when(ipRegionUtil.resolve("116.252.0.1")).thenReturn(nanning());

        Map<String, Object> result = service.checkAfterLogin(USERNAME, "116.252.0.1", userAgent());

        assertFalse((Boolean) result.get("changed"));
        verify(mailService, never()).sendAlert(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void differentCitySendsAlertAndConsumesQuota() throws Exception {
        when(valueOperations.get(BASELINE_KEY)).thenReturn(json(nanning()));
        when(ipRegionUtil.resolve("101.80.0.1")).thenReturn(shanghai());
        when(valueOperations.increment(anyString())).thenReturn(1L);

        Map<String, Object> result = service.checkAfterLogin(USERNAME, "101.80.0.1", userAgent());

        assertTrue((Boolean) result.get("changed"));
        assertTrue((Boolean) result.get("warned"));
        assertEquals("上海", result.get("currentLocation"));
        assertEquals("广西 南宁", result.get("previousLocation"));
        verify(mailService).sendAlert(eq("cyan@example.com"), eq("cyan"), eq("上海"),
                eq("广西 南宁"), eq("2026-11-04 10:00:00"), anyString(), eq("Windows · Chrome"));
    }

    @Test
    void userWithoutEmailIsNotAlerted() throws Exception {
        User user = new User();
        user.setUsername(USERNAME);
        user.setNickname("cyan");
        user.setEmail("  ");
        when(userRepository.findByUsername(USERNAME)).thenReturn(Optional.of(user));
        when(valueOperations.get(BASELINE_KEY)).thenReturn(json(nanning()));
        when(ipRegionUtil.resolve("101.80.0.1")).thenReturn(shanghai());

        Map<String, Object> result = service.checkAfterLogin(USERNAME, "101.80.0.1", userAgent());

        assertTrue((Boolean) result.get("changed"));
        assertNull(result.get("warned"));
        verify(mailService, never()).sendAlert(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void dailyQuotaExceededDoesNotAlert() throws Exception {
        when(valueOperations.get(BASELINE_KEY)).thenReturn(json(nanning()));
        when(ipRegionUtil.resolve("101.80.0.1")).thenReturn(shanghai());
        when(valueOperations.increment(anyString())).thenReturn(3L);

        Map<String, Object> result = service.checkAfterLogin(USERNAME, "101.80.0.1", userAgent());

        assertTrue((Boolean) result.get("changed"));
        assertNull(result.get("warned"));
        verify(mailService, never()).sendAlert(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void unknownIpSkipsDetection() {
        when(ipRegionUtil.resolve("192.168.1.1")).thenReturn(null);

        Map<String, Object> result = service.checkAfterLogin(USERNAME, "192.168.1.1", null);

        assertFalse((Boolean) result.get("changed"));
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
        verify(mailService, never()).sendAlert(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void clearSnapshotDeletesBaseline() {
        service.clearSnapshot(USERNAME);
        verify(redisTemplate).delete(BASELINE_KEY);
    }

    @Test
    void clearSnapshotIgnoresBlankUsername() {
        service.clearSnapshot(" ");
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    void comparisonFallsBackToProvinceThenCountry() {
        assertFalse(LoginLocationAlertServiceImpl.isSameLocation(record(nanning()), shanghai()));
        assertTrue(LoginLocationAlertServiceImpl.isSameLocation(
                new LoginLocationAlertServiceImpl.LastLogin("中国", "广西", null, "广西", ""), nanning()));
        assertFalse(LoginLocationAlertServiceImpl.isSameLocation(
                new LoginLocationAlertServiceImpl.LastLogin("美国", null, null, "美国", ""), shanghai()));
        assertFalse(LoginLocationAlertServiceImpl.isSameLocation(record(nanning()), hongKong()));
        assertTrue(LoginLocationAlertServiceImpl.isSameLocation(null, shanghai()));
    }

    @Test
    void summarizesDeviceWithoutIp() {
        assertEquals("Windows · Chrome", LoginLocationAlertServiceImpl.summarizeDevice(userAgent()));
        assertEquals("未知设备", LoginLocationAlertServiceImpl.summarizeDevice(" "));
    }

    @Test
    void recognizesOwnClientsBeforeBrowserFragments() {
        // Electron 外壳的 UA 也含 Chrome/，必须优先识别成自有客户端
        assertEquals("EIM PC 客户端（Windows）", LoginLocationAlertServiceImpl.summarizeDevice(
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                        + "Chrome/126.0.0.0 Electron/31.0.0 EIMPC/7.26.12.2 Safari/537.36"));
        // 没有 EIMPC 标记时，至少还能靠 Electron/ 认出来
        assertEquals("EIM PC 客户端（Windows）", LoginLocationAlertServiceImpl.summarizeDevice(
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/126.0.0.0 Electron/31.0.0 Safari/537.36"));
        // Flutter 移动端（Dart 的 UA 不含系统名，只到客户端级别）
        assertEquals("EIM 手机客户端", LoginLocationAlertServiceImpl.summarizeDevice(
                "Dart/3.9 (dart:io)"));
    }

    private LoginLocationAlertServiceImpl.LastLogin record(IpRegionUtil.IpLocation location) {
        return new LoginLocationAlertServiceImpl.LastLogin(location.country(), location.province(),
                location.cityKey(), location.displayName(), "2026-11-04 10:00:00");
    }

    private String json(IpRegionUtil.IpLocation location) throws Exception {
        return objectMapper.writeValueAsString(record(location));
    }

    private IpRegionUtil.IpLocation nanning() {
        return new IpRegionUtil.IpLocation("中国", "广西", "南宁", "广西|南宁", "广西 南宁");
    }

    private IpRegionUtil.IpLocation shanghai() {
        return new IpRegionUtil.IpLocation("中国", "上海", "上海", "上海|上海", "上海");
    }

    private IpRegionUtil.IpLocation hongKong() {
        return new IpRegionUtil.IpLocation("中国", "中国香港", null, null, "中国香港");
    }

    private String userAgent() {
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/120.0.0.0 Safari/537.36";
    }
}
