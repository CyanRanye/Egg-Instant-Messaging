package com.im.pivot.dto;

import lombok.Data;

/**
 * 滑动验证挑战响应
 *
 * <p>坐标以 300×160 的逻辑画布为基准</p>
 */
@Data
public class CaptchaChallengeResponse {
    /** 一次性挑战 ID，校验时回传 */
    private String challengeId;
    /** 缺口左上角横坐标（300×160 基准） */
    private int targetX;
    /** 缺口左上角纵坐标（300×160 基准） */
    private int targetY;
    /** 挑战有效期（秒） */
    private long expiresIn;
    /** 验证通过后免验证凭证的有效期（秒），供前端展示“N 天内免验证” */
    private long passTtlSeconds;
}
