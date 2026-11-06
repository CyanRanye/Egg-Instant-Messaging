package com.im.pivot.service;

import com.im.pivot.service.impl.PendingRecallServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P0-1 的真实 Redis 校验：确认 Lua 脚本语法与「判定 + 移除」语义。
 *
 * <p>默认跳过，手动运行：
 * <pre>
 * REDIS_IT=true mvn -pl im-business -am -Dtest=PendingRecallRedisIT \
 *   -Dsurefire.failIfNoSpecifiedTests=false test
 * </pre>
 * 依赖本地 Redis(127.0.0.1:6379)。</p>
 */
@EnabledIfEnvironmentVariable(named = "REDIS_IT", matches = "true")
class PendingRecallRedisIT {

    private static final String KEY = "im:private:recall:pending";

    private LettuceConnectionFactory factory;
    private StringRedisTemplate redis;
    private PendingRecallServiceImpl service;

    @BeforeEach
    void setUp() {
        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration("127.0.0.1", 6379);
        factory = new LettuceConnectionFactory(config);
        factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory);
        redis.afterPropertiesSet();
        redis.delete(KEY);
        service = new PendingRecallServiceImpl(redis);
    }

    @AfterEach
    void tearDown() {
        redis.delete(KEY);
        factory.destroy();
    }

    @Test
    void luaReturnsOnlyPendingIdsAndRemovesThem() {
        redis.opsForSet().add(KEY, "1", "3");

        Set<Long> hits = service.filterPending(List.of(1L, 2L, 3L));

        assertEquals(Set.of(1L, 3L), hits);
        assertTrue(redis.opsForSet().members(KEY).isEmpty(), "命中的 ID 应被脚本移除");
    }

    @Test
    void sameBatchRunsOnlyOnceAndSecondCallHasNoHits() {
        redis.opsForSet().add(KEY, "42");

        assertEquals(Set.of(42L), service.filterPending(List.of(42L)));
        assertTrue(service.filterPending(List.of(42L)).isEmpty(), "第二次不应再次命中");
    }

    @Test
    void emptyPendingSetReturnsEmpty() {
        assertTrue(service.filterPending(List.of(1L, 2L)).isEmpty());
        assertFalse(redis.hasKey(KEY));
    }
}
