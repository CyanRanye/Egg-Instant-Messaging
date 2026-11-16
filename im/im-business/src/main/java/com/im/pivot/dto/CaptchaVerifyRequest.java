package com.im.pivot.dto;

import lombok.Data;

/**
 * 滑动验证提交请求
 */
@Data
public class CaptchaVerifyRequest {
    /** 挑战 ID（服务端签发，一次性） */
    private String challengeId;
    /** 滑块最终水平位移，单位像素（300×160 基准画布） */
    private Integer offsetX;
    /** 本次拖动耗时（毫秒），用于识别“瞬移式”脚本 */
    private Long duration;
    /** 客户端设备标识，必须与签发挑战时一致 */
    private String deviceId;
}
