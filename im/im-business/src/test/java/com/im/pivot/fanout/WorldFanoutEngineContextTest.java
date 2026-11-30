package com.im.pivot.fanout;

import com.im.pivot.config.FanoutEngineConfig;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证三引擎能被 Spring 正常创建，且 {@code @Qualifier} 能正确落到 Lombok 构造器参数上。
 *
 * <p>{@code @Primary} 让未标注的旧注入点继续拿到核心引擎；直播与私聊端点通过
 * {@code @Qualifier("liveFanoutEngine")} / {@code @Qualifier("privateFanoutEngine")} 区分。</p>
 */
class WorldFanoutEngineContextTest {

    /** 模拟 LiveStreamHandler / PrivateChatHandler 的字段注入方式 */
    @RequiredArgsConstructor
    static class QualifiedHolder {
        @Qualifier("liveFanoutEngine")
        private final WorldFanoutEngine live;
        @Qualifier("privateFanoutEngine")
        private final WorldFanoutEngine priv;
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(FanoutEngineConfig.class, QualifiedHolder.class)
            .withBean(PropertySourcesPlaceholderConfigurer.class)
            .withPropertyValues("ws.fanout.frame-batch-enabled=true");

    @Test
    void createsThreeEnginesAndHonorsQualifiers() {
        runner.run(context -> {
            assertThat(context).hasBean("worldFanoutEngine");
            assertThat(context).hasBean("liveFanoutEngine");
            assertThat(context).hasBean("privateFanoutEngine");

            WorldFanoutEngine core = context.getBean("worldFanoutEngine", WorldFanoutEngine.class);
            WorldFanoutEngine live = context.getBean("liveFanoutEngine", WorldFanoutEngine.class);
            WorldFanoutEngine priv = context.getBean("privateFanoutEngine", WorldFanoutEngine.class);

            // @Primary：未标注的注入点拿到核心引擎
            assertThat(context.getBean(WorldFanoutEngine.class)).isSameAs(core);
            // @Qualifier 必须命中对应实例
            QualifiedHolder holder = context.getBean(QualifiedHolder.class);
            assertThat(holder.live).isSameAs(live);
            assertThat(holder.priv).isSameAs(priv);
            assertThat(holder.live).isNotSameAs(holder.priv);
        });
    }
}
