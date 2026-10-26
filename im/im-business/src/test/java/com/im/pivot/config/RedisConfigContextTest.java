package com.im.pivot.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.handler.PrivateChatHandler;
import com.im.pivot.handler.PrivateChatNodeSubscriber;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.SensitiveWordRefreshSubscriber;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 验证 RedisConfig 能创建并启动监听容器，且不会因 PrivateChatNodeSubscriber
 * 依赖 PrivateChatHandler 形成循环依赖。
 *
 * 需要本地 Redis；设置 REDIS_IT=true 后运行。
 */
@EnabledIfEnvironmentVariable(named = "REDIS_IT", matches = "true")
class RedisConfigContextTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(RedisConfig.class, PrivateChatNodeSubscriber.class, NodeIdentity.class)
            .withBean(PrivateChatHandler.class, () -> mock(PrivateChatHandler.class))
            .withBean(RedisMessageSubscriber.class, () -> mock(RedisMessageSubscriber.class))
            .withBean(SensitiveWordRefreshSubscriber.class, () -> mock(SensitiveWordRefreshSubscriber.class))
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withPropertyValues(
                    "spring.data.redis.host=127.0.0.1",
                    "spring.data.redis.port=6379",
                    "spring.data.redis.password=",
                    "spring.data.redis.database=0");

    @Test
    void createsListenerContainerWithPrivateChatNodeSubscriber() {
        runner.run(context -> assertThat(context)
                .hasSingleBean(RedisMessageListenerContainer.class)
                .hasSingleBean(PrivateChatNodeSubscriber.class));
    }
}
