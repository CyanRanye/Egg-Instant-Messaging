package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.dto.CaptchaImageResponse;
import com.im.pivot.service.CaptchaService;
import com.im.pivot.util.IpUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 登录图形验证码控制器
 *
 * <p>只负责出图；答案校验发生在各登录接口里，与 yb-master 的
 * {@code /captchaImage + /login} 流程一致。</p>
 */
@RestController
@RequestMapping("/api/captcha")
@RequiredArgsConstructor
public class CaptchaController {

    private final CaptchaService captchaService;

    /** 获取验证码图片（登录页调用，点击图片可刷新） */
    @GetMapping("/image")
    public R<CaptchaImageResponse> image(HttpServletRequest request) {
        return R.ok(captchaService.createImage(IpUtils.getClientIp(request)));
    }
}
