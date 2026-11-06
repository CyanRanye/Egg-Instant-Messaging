package com.im.pivot.handler;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1-2 的真实 Redis 校验：pipeline 批量 HGETALL 的返回结构、字节归一化与缺失房间处理。
 *
 * <p>默认跳过，手动运行：
 * <pre>
 * REDIS_IT=true mvn -pl im-business -am -Dtest=LiveStreamRoomListRedisIT \
 *   -Dsurefire.failIfNoSpecifiedTests=false test
 * </pre>
 * 依赖本地 Redis(127.0.0.1:6379)。</p>
 */
@EnabledIfEnvironmentVariable(named = "REDIS_IT", matches = "true")
class LiveStreamRoomListRedisIT {

    private static final String ROOM_KEY_PREFIX = "live:room:";

    private LettuceConnectionFactory factory;
    private StringRedisTemplate redis;

    @BeforeEach
    void setUp() {
        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration("127.0.0.1", 6379);
        factory = new LettuceConnectionFactory(config);
        factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory);
        redis.afterPropertiesSet();
        clearRooms();
    }

    @AfterEach
    void tearDown() {
        clearRooms();
        factory.destroy();
    }

    private void clearRooms() {
        redis.delete(List.of(ROOM_KEY_PREFIX + "r1", ROOM_KEY_PREFIX + "r2"));
    }

    @Test
    void pipelineReturnsParsedRoomsAndSkipsMissingKeys() {
        redis.opsForHash().putAll(ROOM_KEY_PREFIX + "r1", Map.of(
                "id", "r1", "title", "房间一", "host", "alice", "hostNode", "node-a",
                "createdAt", "1700000000000"));
        redis.opsForHash().putAll(ROOM_KEY_PREFIX + "r2", Map.of(
                "id", "r2", "title", "房间二", "host", "bob", "hostNode", "node-b"));

        Map<String, LiveStreamHandler.RoomInfo> rooms = LiveStreamHandler.loadRoomsFromRedis(
                redis, List.of("r1", "r2", "missing"));

        assertEquals(2, rooms.size(), "不存在的房间不应出现在结果里");
        LiveStreamHandler.RoomInfo r1 = rooms.get("r1");
        assertNotNull(r1);
        assertEquals("房间一", r1.title);
        assertEquals("alice", r1.host);
        assertEquals("node-a", r1.hostNode);
        assertNotNull(r1.createdAt, "createdAt 应被解析为 Date");
        assertEquals("r2", rooms.get("r2").id);
    }

    @Test
    void emptyIdListDoesNotTouchRedis() {
        assertTrue(LiveStreamHandler.loadRoomsFromRedis(redis, List.of()).isEmpty());
    }

    @Test
    void singleRoomLoadStillWorks() {
        redis.opsForHash().putAll(ROOM_KEY_PREFIX + "r1", Map.of("id", "r1", "title", "房间一"));

        LiveStreamHandler.RoomInfo room = LiveStreamHandler.loadRoom(redis, "r1");
        assertNotNull(room);
        assertEquals("房间一", room.title);

        assertNull(LiveStreamHandler.loadRoom(redis, "missing"));
    }
}
