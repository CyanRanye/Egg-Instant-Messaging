package com.im.pivot.service;

import java.util.Base64;

/**
 * TRTC userSig 签发（TLS-Sig v2）
 *
 * <p>算法固定：HMAC-SHA256 签名 → 组装 JSON → zlib 压缩 → Base64。
 * 与官方 Java 示例等价，只是去掉了 userbuf 分支（本项目不需要）。
 *
 * @see <a href="https://cloud.tencent.com/document/product/647/17275">UserSig 计算方式</a>
 */
public interface RtcUserSigService {
    /** 按默认有效期签发 */
    String genUserSig(String userId);

    /**
     * @param userId        只含字母/数字/下划线/中划线，长度 ≤ 32（TRTC 限制）
     * @param expireSeconds 有效期（秒），最小 60
     */
    String genUserSig(String userId, long expireSeconds);
}
