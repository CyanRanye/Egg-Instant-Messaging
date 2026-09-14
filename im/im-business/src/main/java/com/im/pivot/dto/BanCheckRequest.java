package com.im.pivot.dto;

import lombok.Data;

/**
 * 封禁检查请求 DTO
 */
@Data
public class BanCheckRequest {
    private String credential; // 用户名或邮箱
}
