package com.im.pivot.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 滑动验证配置（Nacos / im.captcha）
 *
 * <p>全部参数都走配置中心，代码里不再出现 {@code @Value("${im.captcha.xxx:默认值}")}。
 * 好处是改阈值不用重新打包：{@code @ConfigurationProperties} 的 Bean 由 Spring Cloud 统一
 * rebind，配置刷新时即可拿到新值（没有开启刷新则下次启动生效）。</p>
 *
 * <p>注意：缺口坐标的取值范围（画布宽高、拼图块尺寸）不在这里，
 * 它们必须与前端 {@code SlideCaptcha.vue} 的 W / H / L 常量严格一致，
 * 属于前后端协议，改配置没法同步改前端，所以留在代码常量里。</p>
 */
@Data
@Component
@ConfigurationProperties("im.captcha")
public class CaptchaProperties {

    /** 是否强制登录前完成滑动验证；关闭后人机验证接口仍可用，但登录不再拦截 */
    private boolean enabled = true;

    /** 挑战有效期（秒）：缺口坐标只在这么长时间内有效，且验证一次立即作废 */
    private long challengeTtlSeconds = 120;

    /** 免验证凭证有效期（天）：每次登录成功自动续期，活跃设备不会反复验证 */
    private long passTtlDays = 7;

    /** 允许的像素偏差，超出即判定拼图位置错误 */
    private int tolerancePx = 6;

    /** 合理的最短拖动耗时（毫秒），低于该值视为脚本瞬移 */
    private long minDurationMs = 90;

    /** 单 IP 每分钟最多签发多少个挑战，< =0 表示不限流 */
    private int maxChallengesPerMinute = 20;

    /**
     * 凭证签名专用密钥。
     *
     * <p>留空则从 {@code jwt.secret-key} 派生，两者都不配时才退化为内置派生盐（仅开发环境）。
     * 单独配一把密钥的目的是：滑动验证凭证与用户 Token 不共用密钥，
     * 换 JWT 密钥时不会顺手让所有设备的免验证状态一起失效。</p>
     */
    private String secretKey;

    /**
     * 派生盐。改这个值等于换一把 HMAC 密钥，所有已签发凭证立即失效（设备需重新验证一次）。
     */
    private String keySalt = "eim-captcha-pass:cyan";
}
