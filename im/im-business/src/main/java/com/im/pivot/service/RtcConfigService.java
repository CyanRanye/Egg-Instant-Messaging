package com.im.pivot.service;

import java.util.Map;

/**
 * RTC 配置下发服务。
 *
 * <p>前端每次进房前拉一次（前端侧带 60s 缓存），据此决定走 TRTC 还是自建 WebRTC。
 * 模式由 Nacos 在服务启动时决定，这里只如实回答当前生效的模式，运行期不切换。</p>
 *
 * <p>安全：secret-key 永远不出服务端，前端只拿到 userSig（与 userId 绑定、有有效期）。</p>
 */
public interface RtcConfigService {
    /**
     * 获取当前生效的 RTC 配置
     *
     * @param scene    live / call / voiceroom / remote（远程控屏）
     * @param roomKey  业务房间标识（房间名 / 通话会话 id / 直播房间号），为空则落到该场景 default 房间
     * @param role     直播场景专用：anchor（主播）| audience（观众），缺省 anchor
     * @param username 网关注入的当前用户名
     */
    Map<String, Object> config(String scene, String roomKey, String role, String username);
}
