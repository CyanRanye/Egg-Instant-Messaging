package com.im.pivot.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 图形验证码响应
 *
 * <p>前端拿到 {@code image} 后直接以 {@code data:image/png;base64,} 前缀展示；
 * 登录时把 {@code captchaId} 与用户输入的 {@code captchaCode} 一起提交。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CaptchaImageResponse {
    /** 验证码唯一标识，服务端据此取回 Redis 中的答案 */
    private String captchaId;
    /** base64 编码的 PNG 图片（不含 data URI 前缀） */
    private String image;
    /** 有效期（秒），前端可用于提示 */
    private long ttlSeconds;
}
