package com.im.pivot.dto;

import lombok.Data;

/**
 * 滑动验证通过后的签发结果
 */
@Data
public class CaptchaVerifyResponse {
    /** 免验证凭证（签名串，绑定设备，可被服务端吊销） */
    private String token;
    /** 过期时间戳（毫秒） */
    private long expiresAt;
    /** 剩余有效期（秒） */
    private long expiresIn;
}
