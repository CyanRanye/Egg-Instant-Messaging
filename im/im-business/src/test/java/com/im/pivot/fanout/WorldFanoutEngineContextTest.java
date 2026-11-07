package com.im.pivot.fanout;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 WorldFanoutEngine 能被 Spring 正常创建：
 * 类里有一个 @Autowired 的 public 构造器（带 @Value）和一个包内测试构造器，
 * 这里确认 Spring 选中的是带 @Value 的构造器。
 *
 * <p>合批开关与直播队列容量没有代码内默认值（统一由 Nacos 下发，键缺失时启动失败），
 * 所以测试显式提供这两个键，作为「Nacos 必须包含哪些键」的契约样例。</p>
 */
class WorldFanoutEngineContextTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(WorldFanoutEngine.class)
            .withBean(PropertySourcesPlaceholderConfigurer.class)
            // 无默认值的键必须由配置中心提供：这里给出与 Nacos 相同的最小集
            .withPropertyValues(
                    "ws.fanout.frame-batch-enabled=true",
                    "ws.live.outbound-queue-capacity=4");

    @Test
    void springCreatesEngineWithNacosProperties() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(WorldFanoutEngine.class);
            assertThat(context.getBean(WorldFanoutEngine.class).size()).isZero();
        });
    }
}
