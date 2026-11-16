package com.im.pivot.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.FileSystemResource;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 配置绑定回归：Nacos 模板里的 im.captcha 必须能完整落到 {@link CaptchaProperties}。
 *
 * <p>这个测试防的是一类很隐蔽的错误——给字段改了名却忘了同步 Nacos 模板里的键。
 * 键名对不上时 Spring 只会静默走默认值，线上表现为「配置改了但没生效」。</p>
 */
class CaptchaPropertiesYamlTest {

    /** 从当前模块向上查找仓库里的 Nacos 模板，避免写死绝对路径 */
    private static File locateTemplate() {
        File dir = new File(System.getProperty("user.dir")).getAbsoluteFile();
        while (dir != null) {
            File candidate = new File(dir, "Docker/deploy/nacos-config/im.yml");
            if (candidate.isFile()) {
                return candidate;
            }
            dir = dir.getParentFile();
        }
        return null;
    }

    @Test
    void bindsFromNacosTemplate() throws Exception {
        File template = locateTemplate();
        assumeTrue(template != null, "未找到 Docker/deploy/nacos-config/im.yml，跳过");

        List<PropertySource<?>> loaded = new YamlPropertySourceLoader()
                .load("nacos-im", new FileSystemResource(template));
        MutablePropertySources sources = new MutablePropertySources();
        loaded.forEach(sources::addLast);
        Binder binder = new Binder(ConfigurationPropertySources.from(sources));

        CaptchaProperties props = binder.bind("im.captcha", Bindable.of(CaptchaProperties.class)).orElse(null);
        assertNotNull(props, "im.captcha 未绑定成功");

        Set<String> yamlKeys = new HashSet<>();
        for (PropertySource<?> ps : sources) {
            if (!(ps instanceof EnumerablePropertySource<?> enumerable) || enumerable.getPropertyNames() == null) {
                continue;
            }
            for (String name : enumerable.getPropertyNames()) {
                if (name.startsWith("im.captcha.")) {
                    yamlKeys.add(name.substring("im.captcha.".length()).replaceAll("\\[.*", ""));
                }
            }
        }
        Set<String> expected = Set.of("enabled", "challenge-ttl-seconds", "pass-ttl-days", "tolerance-px",
                "min-duration-ms", "max-challenges-per-minute", "secret-key", "key-salt");
        assertEquals(expected, yamlKeys, "Nacos 模板中的 im.captcha 键集合与配置类不一致");

        assertTrue(props.isEnabled());
        assertEquals(120, props.getChallengeTtlSeconds());
        assertEquals(7, props.getPassTtlDays());
        assertEquals(6, props.getTolerancePx());
        assertEquals(90, props.getMinDurationMs());
        assertEquals(20, props.getMaxChallengesPerMinute());
        assertEquals("eim-captcha-pass:cyan", props.getKeySalt());
    }
}
