package com.im.pivot.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 登录图形验证码配置（Nacos / im.captcha）
 *
 * <p>全部参数走配置中心，改阈值无需重新打包。字段与 Docker/deploy/nacos-config/im.yml
 * 中的 {@code im.captcha.*} 一一对应，{@code CaptchaPropertiesYamlTest} 会校验键集合。</p>
 */
@Data
@Component
@ConfigurationProperties("im.captcha")
public class CaptchaProperties {

    /** 是否强制登录前完成验证码；关闭后登录不再拦截，接口仍可出图 */
    private boolean enabled = true;

    /** 验证码有效期（秒），超时后答案不可再用 */
    private long imageTtlSeconds = 120;

    /** 验证码字符数 */
    private int codeLength = 4;

    /** 单 IP 每分钟最多签发多少张验证码，<=0 表示不限流 */
    private int maxImagesPerMinute = 20;
}
