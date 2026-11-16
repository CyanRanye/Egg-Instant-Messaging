package com.im.pivot.dto;

import lombok.Data;

/**
 * 滑动验证挑战请求
 */
@Data
public class CaptchaChallengeRequest {
    /** 客户端设备标识；挑战会与该设备绑定，避免被其它设备冒用 */
    private String deviceId;
}
