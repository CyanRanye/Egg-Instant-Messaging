package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.R;
import com.im.pivot.dto.CaptchaChallengeRequest;
import com.im.pivot.dto.CaptchaChallengeResponse;
import com.im.pivot.dto.CaptchaStatusRequest;
import com.im.pivot.dto.CaptchaStatusResponse;
import com.im.pivot.dto.CaptchaVerifyRequest;
import com.im.pivot.dto.CaptchaVerifyResponse;
import com.im.pivot.service.CaptchaService;
import com.im.pivot.util.IpUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 滑动验证控制器
 *
 * <p>登录前的人机验证由服务端判卷：挑战坐标、一次性校验、凭证签发都在后端完成，
 * 前端只负责绘制与采集拖动位移。</p>
 */
@RestController
@RequestMapping("/api/captcha")
@RequiredArgsConstructor
public class CaptchaController {

    private final CaptchaService captchaService;

    /**
     * 签发一次性挑战（返回缺口坐标，短 TTL）
     */
    @PostMapping("/challenge")
    @EncryptedApi
    public R<CaptchaChallengeResponse> challenge(@RequestBody(required = false) CaptchaChallengeRequest body,
                                                 HttpServletRequest request) {
        String deviceId = body == null ? null : body.getDeviceId();
        return R.ok(captchaService.createChallenge(deviceId, IpUtils.getClientIp(request)));
    }

    /**
     * 提交拖动结果，服务端判卷并签发免验证凭证
     */
    @PostMapping("/verify")
    @EncryptedApi
    public R<CaptchaVerifyResponse> verify(@RequestBody CaptchaVerifyRequest body) {
        return R.ok(captchaService.verify(body));
    }

    /**
     * 查询本地凭证是否仍被服务端认可（启动时静默校验，避免展示已失效的“免验证”状态）
     */
    @PostMapping("/status")
    @EncryptedApi
    public R<CaptchaStatusResponse> status(@RequestBody CaptchaStatusRequest body) {
        return R.ok(captchaService.status(body.getToken(), body.getDeviceId()));
    }
}
