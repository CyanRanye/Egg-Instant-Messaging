package com.im.pivot.handler;

import com.im.pivot.client.SfuInternalClient;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.entity.User;
import com.im.pivot.fanout.ChatBatcher;
import com.im.pivot.fanout.DanmakuBatcher;
import com.im.pivot.fanout.WorldFanoutEngine;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.LiveViewerCounter;
import com.im.pivot.service.NicknameService;
import com.im.pivot.service.RedisMessagePublisher;
import com.im.pivot.service.RedisMessageSubscriber;
import com.im.pivot.service.SensitiveWordService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.web.socket.WebSocketSession;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * 直播间列表：SCAN 之后的 N 次 HGETALL 合并成一次 pipeline，
 * 单房间与批量路径共用同一份字段解析。
 */
class LiveStreamRoomListTest {

    private static Map<Object, Object> fields(String id, String title, String host) {
        Map<Object, Object> fields = new HashMap<>();
        fields.put("id", id);
        fields.put("title", title);
        fields.put("host", host);
        fields.put("hostNode", "node-1");
        fields.put("createdAt", "1700000000000");
        return fields;
    }

    /** 普通 entries() 返回的字符串字段能正确解析 */
    @Test
    void fromFieldsParsesStringFields() {
        LiveStreamHandler.RoomInfo info =
                LiveStreamHandler.fromFields("room-1", fields("room-1", "标题", "alice"));

        assertNotNull(info);
        assertEquals("room-1", info.id);
        assertEquals("标题", info.title);
        assertEquals("alice", info.host);
        assertEquals("node-1", info.hostNode);
        assertEquals(new Date(1700000000000L), info.createdAt);
    }

    /** pipeline 返回的原始字节字段也能解析（键和值都要归一化） */
    @Test
    void fromFieldsParsesRawByteFields() {
        Map<Object, Object> raw = new HashMap<>();
        raw.put("id".getBytes(StandardCharsets.UTF_8), "room-2".getBytes(StandardCharsets.UTF_8));
        raw.put("title".getBytes(StandardCharsets.UTF_8), "标题2".getBytes(StandardCharsets.UTF_8));
        raw.put("host".getBytes(StandardCharsets.UTF_8), "bob".getBytes(StandardCharsets.UTF_8));

        LiveStreamHandler.RoomInfo info = LiveStreamHandler.fromFields("room-2", raw);

        assertNotNull(info);
        assertEquals("room-2", info.id);
        assertEquals("标题2", info.title);
        assertEquals("bob", info.host);
    }

    /** key 已被并发删除（空 Hash）视为房间不存在 */
    @Test
    void fromFieldsReturnsNullForEmptyHash() {
        assertNull(LiveStreamHandler.fromFields("room-1", Map.of()));
        assertNull(LiveStreamHandler.fromFields("room-1", null));
    }

    /** 缺 id 字段时以扫描出的 roomId 兜底，保证列表项仍有主键 */
    @Test
    void fromFieldsFallsBackToRoomIdWhenIdMissing() {
        Map<Object, Object> raw = new HashMap<>();
        raw.put("host", "alice");

        LiveStreamHandler.RoomInfo info = LiveStreamHandler.fromFields("room-3", raw);

        assertNotNull(info);
        assertEquals("room-3", info.id);
    }

    /** 多个房间只发一次 pipeline，不再逐房间 entries */
    @Test
    void loadRoomsFromRedisUsesSinglePipeline() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        Map<Object, Object> first = fields("room-1", "A", "alice");
        Map<Object, Object> second = fields("room-2", "B", "bob");
        when(redis.executePipelined(any(org.springframework.data.redis.core.RedisCallback.class)))
                .thenReturn(List.<Object>of(first, second));

        Map<String, LiveStreamHandler.RoomInfo> rooms =
                LiveStreamHandler.loadRoomsFromRedis(redis, List.of("room-1", "room-2"));

        assertEquals(2, rooms.size());
        assertEquals("alice", rooms.get("room-1").host);
        assertEquals("bob", rooms.get("room-2").host);
        verify(redis, times(1)).executePipelined(any(org.springframework.data.redis.core.RedisCallback.class));
        verify(redis, never()).opsForHash();
    }

    /** 没有房间时零往返 */
    @Test
    void loadRoomsFromRedisSkipsRedisWhenEmpty() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);

        assertEquals(Map.of(), LiveStreamHandler.loadRoomsFromRedis(redis, List.of()));
        verifyNoInteractions(redis);
    }

    /** pipeline 失败降级为逐房间读取，列表仍可用 */
    @Test
    @SuppressWarnings("unchecked")
    void loadRoomsFromRedisFallsBackToSingleReads() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        org.springframework.data.redis.core.HashOperations<String, Object, Object> hash =
                mock(org.springframework.data.redis.core.HashOperations.class);
        when(redis.opsForHash()).thenReturn(hash);
        when(hash.entries("live:room:room-1")).thenReturn(fields("room-1", "A", "alice"));
        when(redis.executePipelined(any(org.springframework.data.redis.core.RedisCallback.class)))
                .thenThrow(new IllegalStateException("pipeline down"));

        Map<String, LiveStreamHandler.RoomInfo> rooms =
                LiveStreamHandler.loadRoomsFromRedis(redis, List.of("room-1"));

        assertEquals("alice", rooms.get("room-1").host);
    }

    /** 顺序必须与传入 roomIds 对齐，否则字段会串房间 */
    @Test
    void loadRoomsFromRedisKeepsRoomIdAlignment() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        List<Object> values = new java.util.ArrayList<>();
        values.add(fields("room-a", "A", "alice"));
        values.add(fields("room-b", "B", "bob"));
        when(redis.executePipelined(any(org.springframework.data.redis.core.RedisCallback.class)))
                .thenReturn(values);

        Map<String, LiveStreamHandler.RoomInfo> rooms =
                LiveStreamHandler.loadRoomsFromRedis(redis, List.of("room-a", "room-b"));

        assertNotNull(rooms.get("room-a"));
        assertEquals("A", rooms.get("room-a").title);
        assertEquals("B", rooms.get("room-b").title);
    }

    /** 保留一个 LinkedHashMap 断言，确保解析不依赖具体 Map 实现 */
    @Test
    void fromFieldsAcceptsLinkedHashMap() {
        Map<Object, Object> raw = new LinkedHashMap<>(fields("room-1", "A", "alice"));
        assertEquals("alice", LiveStreamHandler.fromFields("room-1", raw).host);
    }

    /** 列表走 ZSET 索引：1 次 ZRANGE + 1 次 pipeline + 1 次批量昵称，不再 SCAN */
    @Test
    @SuppressWarnings("unchecked")
    void listRoomsUsesZsetIndexPipelineAndBatchNicknames() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ZSetOperations<String, String> zset = mock(ZSetOperations.class);
        when(redis.opsForZSet()).thenReturn(zset);
        when(zset.range("live:rooms", 0, -1))
                .thenReturn(new LinkedHashSet<>(List.of("room-1", "room-2")));
        when(redis.executePipelined(any(RedisCallback.class)))
                .thenReturn(List.of(fields("room-1", "A", "alice"), fields("room-2", "B", "bob")));

        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findByUsernameIn(anyList()))
                .thenReturn(List.of(user("alice", "Alice"), user("bob", "Bob")));
        LiveViewerCounter counter = mock(LiveViewerCounter.class);
        when(counter.totals(anyList())).thenReturn(Map.of("room-1", 5));

        LiveStreamHandler handler = handler(redis, userRepository, counter);
        List<Map<String, Object>> rooms = handler.listRoomsFromRedis();

        assertEquals(2, rooms.size());
        assertEquals("Alice", rooms.get(0).get("hostNickname"));
        assertEquals("Bob", rooms.get(1).get("hostNickname"));
        assertEquals(5, rooms.get(0).get("viewers"));
        verify(zset, times(1)).range("live:rooms", 0, -1);
        verify(redis, times(1)).executePipelined(any(RedisCallback.class));
        verify(userRepository, times(1)).findByUsernameIn(anyList());
        // 索引路径不再使用 SCAN，也没有幽灵项需要清理
        verify(redis, never()).scan(any());
        verifyNoMoreInteractions(zset);
    }

    /** 索引中残留、但元数据已被 TTL 清理的房间要从 ZSET 移除 */
    @Test
    @SuppressWarnings("unchecked")
    void listRoomsCleansStaleIndexEntries() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ZSetOperations<String, String> zset = mock(ZSetOperations.class);
        when(redis.opsForZSet()).thenReturn(zset);
        when(zset.range("live:rooms", 0, -1))
                .thenReturn(new LinkedHashSet<>(List.of("room-1", "ghost")));
        // pipeline 对不存在的 key 返回空 Map，与真实 HGETALL 行为一致
        when(redis.executePipelined(any(RedisCallback.class)))
                .thenReturn(List.of(fields("room-1", "A", "alice"), Map.of()));

        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findByUsernameIn(anyList())).thenReturn(List.of(user("alice", "Alice")));
        LiveViewerCounter counter = mock(LiveViewerCounter.class);
        when(counter.totals(anyList())).thenReturn(Map.of());

        LiveStreamHandler handler = handler(redis, userRepository, counter);
        List<Map<String, Object>> rooms = handler.listRoomsFromRedis();

        assertEquals(1, rooms.size(), "过期房间不应出现在列表里");
        ArgumentCaptor<Object[]> removed = ArgumentCaptor.forClass(Object[].class);
        verify(zset).remove(eq("live:rooms"), removed.capture());
        assertArrayEquals(new Object[]{"ghost"}, removed.getValue());
    }

    /** 索引为空时零回源：既不 pipeline 也不查用户表 */
    @Test
    @SuppressWarnings("unchecked")
    void listRoomsSkipsQueriesWhenIndexEmpty() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ZSetOperations<String, String> zset = mock(ZSetOperations.class);
        when(redis.opsForZSet()).thenReturn(zset);
        when(zset.range("live:rooms", 0, -1)).thenReturn(new LinkedHashSet<>());
        UserRepository userRepository = mock(UserRepository.class);
        LiveViewerCounter counter = mock(LiveViewerCounter.class);

        LiveStreamHandler handler = handler(redis, userRepository, counter);

        assertEquals(List.of(), handler.listRoomsFromRedis());
        verify(redis, never()).executePipelined(any(RedisCallback.class));
        verify(userRepository, never()).findByUsernameIn(anyList());
    }

    /** 存量房间续期时幂等补登记索引，避免升级后列表缺房间 */
    @Test
    void renewRoomTtlBackfillsIndexForExistingRoom() throws Exception {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ZSetOperations<String, String> zset = mock(ZSetOperations.class);
        when(redis.opsForZSet()).thenReturn(zset);
        when(redis.hasKey("live:room:r1")).thenReturn(true);

        LiveStreamHandler handler = handler(redis, mock(UserRepository.class), mock(LiveViewerCounter.class));
        java.lang.reflect.Method method = LiveStreamHandler.class
                .getDeclaredMethod("renewRoomTtl", String.class);
        method.setAccessible(true);
        method.invoke(handler, "r1");

        verify(zset, times(1)).add(eq("live:rooms"), eq("r1"), anyDouble());
    }

    /** 活跃房间批量续期：N 个房间只发一次 pipeline，不再逐房间 hasKey/expire */
    @Test
    void renewActiveRoomTtlsUsesSinglePipeline() throws Exception {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        LiveViewerCounter counter = mock(LiveViewerCounter.class);
        LiveStreamHandler handler = handler(redis, mock(UserRepository.class), counter);

        Map<String, WebSocketSession> liveRooms = mapField(handler, "liveRooms");
        Map<String, LiveStreamHandler.RoomInfo> roomInfos = mapField(handler, "roomInfos");
        Map<String, Set<WebSocketSession>> roomSessions = mapField(handler, "roomSessions");
        liveRooms.put("r1", openSession());
        liveRooms.put("r2", openSession());
        roomInfos.put("r1", roomInfo("r1"));
        roomInfos.put("r2", roomInfo("r2"));
        roomSessions.put("r1", Set.of(openSession()));
        when(redis.executePipelined(any(RedisCallback.class)))
                .thenReturn(List.of(Boolean.TRUE, 1L, Boolean.TRUE, 1L));

        invokeRenew(handler);

        verify(redis, times(1)).executePipelined(any(RedisCallback.class));
        verify(redis, never()).hasKey(anyString());
        verify(redis, never()).expire(anyString(), anyLong(), any(java.util.concurrent.TimeUnit.class));
        // 观众 TTL 仍逐房间续期，只续本节点确实有观众的
        verify(counter).renewTtl("r1");
        verify(counter, never()).renewTtl("r2");
    }

    /** EXPIRE 返回 0/false 的房间元数据已过期，按本地缓存重建 */
    @Test
    @SuppressWarnings("unchecked")
    void renewActiveRoomTtlsRebuildsExpiredRoom() throws Exception {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        org.springframework.data.redis.core.HashOperations<String, Object, Object> hash =
                mock(org.springframework.data.redis.core.HashOperations.class);
        ZSetOperations<String, String> zset = mock(ZSetOperations.class);
        when(redis.opsForHash()).thenReturn(hash);
        when(redis.opsForZSet()).thenReturn(zset);
        LiveStreamHandler handler = handler(redis, mock(UserRepository.class), mock(LiveViewerCounter.class));

        Map<String, WebSocketSession> liveRooms = mapField(handler, "liveRooms");
        Map<String, LiveStreamHandler.RoomInfo> roomInfos = mapField(handler, "roomInfos");
        liveRooms.put("r1", openSession());
        roomInfos.put("r1", roomInfo("r1"));
        // 唯一的活跃房间 EXPIRE 返回 false（元数据已被清理）
        when(redis.executePipelined(any(RedisCallback.class)))
                .thenReturn(List.of(Boolean.FALSE, 0L));

        invokeRenew(handler);

        verify(redis, times(1)).expire(eq("live:room:r1"), eq(600L), eq(java.util.concurrent.TimeUnit.SECONDS));
        verify(hash, times(1)).putAll(eq("live:room:r1"), anyMap());
        verify(zset, times(1)).add(eq("live:rooms"), eq("r1"), anyDouble());
    }

    @SuppressWarnings("unchecked")
    private static <T> Map<String, T> mapField(LiveStreamHandler handler, String name) throws Exception {
        java.lang.reflect.Field field = LiveStreamHandler.class.getDeclaredField(name);
        field.setAccessible(true);
        return (Map<String, T>) field.get(handler);
    }

    private static void invokeRenew(LiveStreamHandler handler) throws Exception {
        java.lang.reflect.Method method = LiveStreamHandler.class.getDeclaredMethod("renewActiveRoomTtls");
        method.setAccessible(true);
        method.invoke(handler);
    }

    private static WebSocketSession openSession() {
        WebSocketSession session = mock(WebSocketSession.class);
        try {
            when(session.isOpen()).thenReturn(true);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return session;
    }

    private static LiveStreamHandler.RoomInfo roomInfo(String id) {
        LiveStreamHandler.RoomInfo info = new LiveStreamHandler.RoomInfo();
        info.id = id;
        info.host = "alice";
        info.createdAt = new Date(1700000000000L);
        return info;
    }

    private static LiveStreamHandler handler(StringRedisTemplate redis,
                                             UserRepository userRepository,
                                             LiveViewerCounter counter) {
        return new LiveStreamHandler(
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
    }

    private static User user(String username, String nickname) {
        User user = new User();
        user.setUsername(username);
        user.setNickname(nickname);
        return user;
    }
}
