package com.im.pivot.fanout;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 WorldFanoutEngine 能被 Spring 正常创建：
 * 类里有一个 @Autowired 的 public 构造器（带 @Value）和一个包内测试构造器，
 * 这里确认 Spring 选中的是带 @Value 的构造器，且默认配置可用。
 */
class WorldFanoutEngineContextTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(WorldFanoutEngine.class)
            .withBean(PropertySourcesPlaceholderConfigurer.class);

    @Test
    void springCreatesEngineWithDefaultProperties() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(WorldFanoutEngine.class);
            assertThat(context.getBean(WorldFanoutEngine.class).size()).isZero();
        });
    }
}
