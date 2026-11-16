package com.im.pivot.dto;

import lombok.Data;

/**
 * 免验证凭证状态响应
 */
@Data
public class CaptchaStatusResponse {
    /** 凭证是否仍然有效（服务端认可且未过期） */
    private boolean valid;
    /** 过期时间戳（毫秒）；无效时为 0 */
    private long expiresAt;
    /** 剩余有效期（秒）；无效时为 0 */
    private long remainSeconds;
}
