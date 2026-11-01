package com.im.pivot.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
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
     * 三个场景各占一个号段，避免直播流串进语音房。
     */
    private Map<String, Long> roomIdBase = new LinkedHashMap<>(Map.of(
            "live", 100_000_000L,
            "call", 200_000_000L,
            "voiceroom", 300_000_000L
    ));

    /** 是否走 TRTC；配置写错时安全回落到内网实现，避免整条链路不可用 */
    public boolean isTrtc() {
        return "trtc".equalsIgnoreCase(mode);
    }
}
