package com.im.pivot.storage;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 @Primary 生效：业务类注入 ObjectStorageService 时拿到的是路由实现，
 * 而不是本地/ S3 实现中的某一个。
 */
class StorageWiringTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfig.class)
            .withPropertyValues("storage.type=local");

    @Test
    void injectionResolvesToResilientStorage() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(LocalObjectStorageService.class);
            assertThat(context).hasSingleBean(ResilientObjectStorageService.class);
            assertThat(context.getBean(ObjectStorageService.class))
                    .isInstanceOf(ResilientObjectStorageService.class);
        });
    }

    @Configuration
    @EnableConfigurationProperties(StorageProperties.class)
    @Import({LocalObjectStorageService.class, ResilientObjectStorageService.class})
    static class TestConfig {
    }
}
