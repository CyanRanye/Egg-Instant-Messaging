package com.im.pivot.handler;

import com.im.pivot.client.SfuInternalClient;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.fanout.ChatBatcher;
import com.im.pivot.fanout.DanmakuBatcher;
import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.LiveViewerCounter;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.SensitiveWordService;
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
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * P1-6 的真实 Redis 校验：房间 ZSET 索引驱动列表、pipeline 批量 HGETALL，
 * 以及索引中残留幽灵项的清理。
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
    private static final String ROOM_INDEX_KEY = "live:rooms";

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
        redis.delete(ROOM_INDEX_KEY);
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

    /** 列表由 ZSET 索引驱动，且索引里残留的幽灵房间会被清理 */
    @Test
    void roomIndexDrivesListAndCleansGhosts() {
        redis.opsForHash().putAll(ROOM_KEY_PREFIX + "r1", Map.of(
                "id", "r1", "title", "房间一", "host", "alice", "hostNode", "node-a",
                "createdAt", "1700000000000"));
        redis.opsForZSet().add(ROOM_INDEX_KEY, "r1", 1700000000000L);
        // 幽灵项：索引里有，但元数据已被 TTL 清理
        redis.opsForZSet().add(ROOM_INDEX_KEY, "ghost", 1700000000001L);

        LiveViewerCounter counter = mock(LiveViewerCounter.class);
        when(counter.totals(anyList())).thenReturn(Map.of("r1", 2));
        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findByUsernameIn(anyList())).thenReturn(List.of());

        LiveStreamHandler handler = new LiveStreamHandler(
                mock(RedisMessagePublisher.class),
                mock(RedisMessageSubscriber.class),
                redis,
                mock(SfuInternalClient.class),
                mock(WorldFanoutEngine.class),
                mock(DanmakuBatcher.class),
                mock(ChatBatcher.class),
                counter,
                mock(SensitiveWordService.class),
                mock(NicknameService.class),
                new NodeIdentity(),
                userRepository);

        List<Map<String, Object>> rooms = handler.listRoomsFromRedis();

        assertEquals(1, rooms.size(), "幽灵房间不应出现在列表里");
        assertEquals("alice", rooms.get(0).get("host"));
        assertEquals("alice", rooms.get(0).get("hostNickname"), "查不到昵称时回落账户号");
        assertNotNull(redis.opsForZSet().score(ROOM_INDEX_KEY, "r1"));
        assertNull(redis.opsForZSet().score(ROOM_INDEX_KEY, "ghost"), "幽灵项应被移除");
    }
}
