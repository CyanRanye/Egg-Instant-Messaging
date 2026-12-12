package com.im.pivot.dto;

import lombok.Data;

/**
 * 管理员控制台登录请求
 *
 * <p>在原有账号密码之外携带图形验证码结果，避免管理员登录成为无防护的爆破入口。</p>
 */
@Data
public class AdminLoginRequest {
    private String username;
    private String password;
    /** 图形验证码标识 */
    private String captchaId;
    /** 用户输入的图形验证码 */
    private String captchaCode;
}
