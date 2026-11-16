package com.im.pivot.dto;

import lombok.Data;

/**
 * 免验证凭证状态查询请求
 */
@Data
public class CaptchaStatusRequest {
    /** 本地保存的免验证凭证 */
    private String token;
    /** 客户端设备标识 */
    private String deviceId;
}
