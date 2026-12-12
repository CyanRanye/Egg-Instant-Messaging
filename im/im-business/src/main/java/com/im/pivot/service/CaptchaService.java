package com.im.pivot.service;

import com.im.pivot.dto.CaptchaImageResponse;

/**
 * 登录图形验证码服务
 */
public interface CaptchaService {

    /**
     * 生成一张图形验证码，答案写入 Redis 并绑定唯一 id
     *
     * @param clientIp 客户端 IP，用于出图频率限制
     */
    CaptchaImageResponse createImage(String clientIp);

    /**
     * 校验并消费验证码：无论成败都立即作废，防止重放
     *
     * @throws com.im.pivot.handler.GlobalExceptionHandler.CaptchaRequiredException
     *         未填写、已过期或答案错误时抛出（428），调用方应提示刷新图片
     */
    void validate(String captchaId, String captchaCode);

    /** 总开关，关闭时登录链路跳过校验 */
    boolean isEnabled();
}
