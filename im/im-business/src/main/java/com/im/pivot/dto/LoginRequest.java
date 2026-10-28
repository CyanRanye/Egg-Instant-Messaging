package com.im.pivot.dto;

import lombok.Data;

/**
 * 登录请求 DTO
 *
 * <p>单独定义而不是复用 {@code User} 实体，有两个原因：
 * <ul>
 *   <li>{@code User} 是 JPA 实体，加字段会映射到数据库列；而登录请求里的
 *       {@code deviceId} / {@code remember} 只是协议字段，不该进表。</li>
 *   <li>登录凭证既可能是用户名也可能是邮箱，用 {@code credential} 命名更准确。</li>
 * </ul>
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
