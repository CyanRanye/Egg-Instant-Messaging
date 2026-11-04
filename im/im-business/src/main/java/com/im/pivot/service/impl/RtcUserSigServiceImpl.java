package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.RtcProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * TRTC userSig 签发（TLS-Sig v2）
 *
 * <p>算法固定：HMAC-SHA256 签名 → 组装 JSON → zlib 压缩 → Base64。
 * 与官方 Java 示例等价，只是去掉了 userbuf 分支（本项目不需要）。
 *
 * @see <a href="https://cloud.tencent.com/document/product/647/17275">UserSig 计算方式</a>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RtcUserSigServiceImpl implements RtcUserSigService {

    private final RtcProperties rtcProperties;
    private final ObjectMapper objectMapper;

    /** 按默认有效期签发。 */
    @Override
    public String genUserSig(String userId) {
        return genUserSig(userId, rtcProperties.getSigExpireSeconds());
    }

    /** 按指定有效期签发 userSig。 */
    @Override
    public String genUserSig(String userId, long expireSeconds) {
        if (!rtcProperties.isTrtc()) {
            throw new IllegalStateException("当前 RTC 模式为 native，不应签发 TRTC userSig");
        }
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId 不能为空");
        }
        String secretKey = rtcProperties.getSecretKey();
        String sdkAppId = rtcProperties.getSdkAppId();
        if (secretKey == null || secretKey.isBlank() || sdkAppId == null || sdkAppId.isBlank()) {
            throw new IllegalStateException("im.rtc.sdk-app-id / secret-key 未配置，无法签发 userSig");
        }

        long expire = Math.max(60L, expireSeconds);
        long currTime = System.currentTimeMillis() / 1000L;

        try {
            Map<String, Object> sigDoc = new LinkedHashMap<>();
            sigDoc.put("TLS.ver", "2.0");
            sigDoc.put("TLS.identifier", userId);
            sigDoc.put("TLS.sdkappid", Long.parseLong(sdkAppId));
            sigDoc.put("TLS.expire", expire);
            sigDoc.put("TLS.time", currTime);
            sigDoc.put("TLS.sig", hmacSha256(userId, currTime, expire));

            byte[] json = objectMapper.writeValueAsBytes(sigDoc);
            return Base64.getEncoder().encodeToString(deflate(json));
        } catch (NumberFormatException e) {
            throw new IllegalStateException("im.rtc.sdk-app-id 必须为数字：" + sdkAppId, e);
        } catch (Exception e) {
            throw new IllegalStateException("userSig 生成失败", e);
        }
    }

    /** 待签名原文固定四行 KV，格式不可改，否则服务端验签失败 */
    private String hmacSha256(String userId, long currTime, long expire) throws Exception {
        String contentToBeSigned = "TLS.identifier:" + userId + "\n"
                + "TLS.sdkappid:" + rtcProperties.getSdkAppId() + "\n"
                + "TLS.time:" + currTime + "\n"
                + "TLS.expire:" + expire + "\n";

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(
                rtcProperties.getSecretKey().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] digest = mac.doFinal(contentToBeSigned.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(digest);
    }

    /** zlib 压缩（Deflater 默认带 zlib 头，与服务端解压格式一致） */
    private byte[] deflate(byte[] input) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(input.length);
        try (DeflaterOutputStream dos = new DeflaterOutputStream(out, new Deflater())) {
            dos.write(input);
        }
        return out.toByteArray();
    }
}
