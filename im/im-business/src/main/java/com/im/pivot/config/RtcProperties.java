package com.im.pivot.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RTC 双模配置（Nacos / im.rtc）
 * 前端拿到的只有针对单个 userId 签发的 userSig。
 */
@Data
@Component
@ConfigurationProperties("im.rtc")
public class RtcProperties {

    /** native | trtc，非法值一律按 native 处理 */
    private String mode = "native";

    /** TRTC 应用 ID（控制台 > 应用管理） */
    private String sdkAppId;

    /** TRTC 密钥，仅用于服务端签发 userSig */
    private String secretKey;

    /** userSig 有效期（秒）。语音房为匿名场景，不要设得过长 */
    private long sigExpireSeconds = 7200;

    /**
     * 各场景的房间号基址（TRTC roomId 是 uint32，1 ~ 4294967294）。
     * 各场景各占一个号段，避免直播流串进语音房/远程控屏会话。
     */
    private Map<String, Long> roomIdBase = new LinkedHashMap<>(Map.of(
            "live", 100_000_000L,
            "call", 200_000_000L,
            "voiceroom", 300_000_000L,
            "remote", 400_000_000L
    ));

    /**
     * native（内网自建）模式下下发给浏览器的 ICE 服务器。
     *
     * <p>远程控屏原来把 Google 公共 STUN 硬编码在前端：内网生产环境没有外网时，
     * 这些 STUN 只会拖慢 ICE 收集，而同网段 host candidate 本来就能直连。
     * 这里改为由服务端下发，留空即 iceServers = []（纯内网直连）；
     * 跨网段/跨 NAT 的内网可配置自建 STUN/TURN：</p>
     *
     * <pre>
     * im:
     *   rtc:
     *     ice-servers:
     *       - urls: stun:10.0.0.5:3478
     *       - urls: turn:10.0.0.5:3478?transport=udp
     *         username: eim
     *         credential: CHANGE_ME
     * </pre>
     */
    private List<Map<String, Object>> iceServers = new ArrayList<>();

    /** 是否走 TRTC；配置写错时安全回落到内网实现，避免整条链路不可用 */
    public boolean isTrtc() {
        return "trtc".equalsIgnoreCase(mode);
    }
}
