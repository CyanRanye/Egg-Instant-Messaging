package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.config.RtcProperties;
import com.im.pivot.service.RtcRoomIdService;
import com.im.pivot.service.RtcUserSigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * RTC 配置下发
 *
 * <p>前端每次进房前拉一次（前端侧带 60s 缓存），据此决定走 TRTC 还是自建 WebRTC。
 * 模式由 Nacos 在服务启动时决定，这里只如实回答当前生效的模式，运行期不切换。
 *
 * <p>返回体（trtc 模式）：
 * <pre>
 * {
 *   "mode": "trtc",
 *   "scene": "voiceroom",
 *   "sdkAppId": 1400000000,
 *   "userId": "alice",
 *   "userSig": "eJyrVare...",
 *   "roomId": 300000001,
 *   "expireAt": 1761546000000,
 *   "trtcScene": "live",
 *   "role": "anchor"
 * }
 * </pre>
 *
 * <p>安全：secret-key 永远不出服务端，前端只拿到 userSig（与 userId 绑定、有有效期）。
 */
@Slf4j
@RestController
@RequestMapping("/api/rtc")
@RequiredArgsConstructor
public class RtcController {

    private static final String USER_ID_PATTERN = "^[A-Za-z0-9_-]{1,32}$";

    private final RtcProperties rtcProperties;
    private final RtcUserSigService rtcUserSigService;
    private final RtcRoomIdService rtcRoomIdService;

    /**
     * 获取当前生效的 RTC 配置
     *
     * @param scene    live / call / voiceroom
     * @param roomKey  业务房间标识（房间名 / 通话会话 id / 直播房间号），为空则落到该场景 default 房间
     * @param role     直播场景专用：anchor（主播）| audience（观众），缺省 anchor
     * @param username 网注入的当前用户名
     */
    @GetMapping("/config")
    public R<?> config(@RequestParam(defaultValue = "call") String scene,
                       @RequestParam(required = false) String roomKey,
                       @RequestParam(required = false) String role,
                       @RequestHeader(value = "X-Username", required = false) String username) {

        String normalizedScene = normalizeScene(scene);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("scene", normalizedScene);

        // 内网模式：前端继续用组件内原有的 mediasoup / P2P 实现
        if (!rtcProperties.isTrtc()) {
            data.put("mode", "native");
            return R.ok(data);
        }

        data.put("mode", "trtc");

        // 配置不全时显式降级，而不是抛错让整条链路不可用
        if (isBlank(rtcProperties.getSdkAppId()) || isBlank(rtcProperties.getSecretKey())) {
            log.error("[rtc] im.rtc.sdk-app-id / secret-key 缺失，降级为 native 模式");
            data.put("mode", "native");
            data.put("degraded", true);
            return R.ok(data);
        }

        try {
            String userId = toTrtcUserId(username);
            long expireSeconds = rtcProperties.getSigExpireSeconds();
            long roomId = rtcRoomIdService.resolve(normalizedScene, roomKey);

            data.put("sdkAppId", Long.parseLong(rtcProperties.getSdkAppId()));
            data.put("userId", userId);
            data.put("userSig", rtcUserSigService.genUserSig(userId, expireSeconds));
            data.put("roomId", roomId);
            data.put("expireAt", System.currentTimeMillis() + expireSeconds * 1000L);
            // 直播/语音房走 live 场景（角色分明），通话走 rtc 场景
            data.put("trtcScene", "call".equals(normalizedScene) ? "rtc" : "live");
            // 直播场景：主播可上行，观众只下行。其余场景双方都是主播（可开麦）
            data.put("role", "audience".equalsIgnoreCase(role) ? "audience" : "anchor");
            return R.ok(data);
        } catch (Exception e) {
            log.error("[rtc] 配置下发失败，降级为 native 模式，scene={}", normalizedScene, e);
            data.put("mode", "native");
            data.put("degraded", true);
            return R.ok(data);
        }
    }

    /**
     * 生成 TRTC 允许的 userId
     *
     * <p>TRTC 只接受字母/数字/下划线/中划线且 ≤32 字符。中文昵称、邮箱等一律走 SHA-256
     * 前缀映射，保证同一用户每次拿到同一个 id（否则重连会被当成新用户，房间内出现两个人）。
     */
    private String toTrtcUserId(String username) {
        if (!isBlank(username) && username.matches(USER_ID_PATTERN)) {
            return username;
        }
        if (!isBlank(username)) {
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                String hex = HexFormat.of().formatHex(md.digest(username.getBytes(StandardCharsets.UTF_8)));
                return "u" + hex.substring(0, 20);
            } catch (Exception e) {
                log.warn("[rtc] userId 哈希失败，回退随机 id", e);
            }
        }
        // 匿名且无身份信息：仅本次会话有效，重连会换 id
        return "anon_" + Long.toHexString(ThreadLocalRandom.current().nextLong() & 0xFFFFFFFFL);
    }

    private String normalizeScene(String scene) {
        if (scene == null) {
            return "call";
        }
        return switch (scene.toLowerCase()) {
            case "live" -> "live";
            case "voiceroom" -> "voiceroom";
            default -> "call";
        };
    }

    private boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
