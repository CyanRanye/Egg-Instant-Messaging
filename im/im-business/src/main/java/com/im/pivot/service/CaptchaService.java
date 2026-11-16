package com.im.pivot.service;

import com.im.pivot.dto.CaptchaChallengeResponse;
import com.im.pivot.dto.CaptchaStatusResponse;
import com.im.pivot.dto.CaptchaVerifyRequest;
import com.im.pivot.dto.CaptchaVerifyResponse;

/**
 * 滑动验证服务（服务端签发与判卷）
 */
public interface CaptchaService {

    /**
     * 签发一次性挑战：服务端生成缺口坐标并存入 Redis，短 TTL
     *
     * @param deviceId 客户端设备标识，挑战会与其绑定
     * @param clientIp 客户端 IP，用于挑战频率限制
     */
    CaptchaChallengeResponse createChallenge(String deviceId, String clientIp);

    /**
     * 判卷并签发免验证凭证。挑战一经校验立即作废（无论成败）
     */
    CaptchaVerifyResponse verify(CaptchaVerifyRequest request);

    /**
     * 查询免验证凭证是否仍被服务端认可
     */
    CaptchaStatusResponse status(String token, String deviceId);

    /**
     * 登录前置校验：凭证无效时抛 428，要求前端先完成滑动验证
     */
    void requirePass(String token, String deviceId);

    /**
     * 登录成功后续期凭证（滑动过期，避免活跃设备到期重新验证）
     *
     * @return 续期后的新凭证；无法续期时返回 null（不影响登录）
     */
    CaptchaVerifyResponse renewPass(String token, String deviceId);
}
