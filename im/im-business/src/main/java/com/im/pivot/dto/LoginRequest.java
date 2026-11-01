package com.im.pivot.dto;

import lombok.Data;

/**
 * 登录请求 DTO
 */
@Data
public class LoginRequest {
    /** 用户名或邮箱 */
    private String username;
    private String password;
    /** 客户端设备标识；缺失时由服务端兜底生成一个，保证顶号检测仍可工作 */
    private String deviceId;
    /** 是否记住账号名，仅前端使用，服务端忽略 */
    private Boolean remember;
}
