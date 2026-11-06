package com.im.pivot.handler;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
}
