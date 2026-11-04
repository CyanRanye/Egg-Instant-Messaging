package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.service.RtcConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RTC 配置下发
 *
 * <p>前端每次进房前拉一次（前端侧带 60s 缓存），据此决定走 TRTC 还是自建 WebRTC。
 * 模式由 Nacos 在服务启动时决定，这里只如实回答当前生效的模式，运行期不切换。</p>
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
 */
@RestController
@RequestMapping("/api/rtc")
@RequiredArgsConstructor
public class RtcController {

    private final RtcConfigService rtcConfigService;

    /**
     * 获取当前生效的 RTC 配置
     *
     * @param scene    live / call / voiceroom / remote（远程控屏）
     * @param roomKey  业务房间标识（房间名 / 通话会话 id / 直播房间号），为空则落到该场景 default 房间
     * @param role     直播场景专用：anchor（主播）| audience（观众），缺省 anchor
     * @param username 网关注入的当前用户名
     */
    @GetMapping("/config")
    public R<?> config(@RequestParam(defaultValue = "call") String scene,
                       @RequestParam(required = false) String roomKey,
                       @RequestParam(required = false) String role,
                       @RequestHeader(value = "X-Username", required = false) String username) {
        return R.ok(rtcConfigService.config(scene, roomKey, role, username));
    }
}
