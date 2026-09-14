package com.im.pivot.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 验证码配置类
 */
@Data
@Component
@ConfigurationProperties("verify-code")
public class VerifyCodeProperties {
    private Long expireSeconds;
    private Long resendIntervalSeconds;
    private Integer dailyLimit;
    private Integer length;
}