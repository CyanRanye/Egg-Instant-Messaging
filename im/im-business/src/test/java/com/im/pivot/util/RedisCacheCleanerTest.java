package com.im.pivot.util;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.im.pivot.config.NodeIdentity;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * RedisCacheCleaner 的 SCAN 游标化验证：
 * 清理必须走 SCAN 增量遍历 + 分批 UNLINK，绝不回退到 KEYS 全键空间阻塞扫描。
 */
class RedisCacheCleanerTest {

    @SuppressWarnings("unchecked")
    private final RedisTemplate<String, Object> template = mock(RedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final StringRedisTemplate stringTemplate = mock(StringRedisTemplate.class);
    private final NodeIdentity nodeIdentity = mock(NodeIdentity.class);
    private RedisCacheCleaner cleaner;

    @BeforeEach
    void setUp() {
        cleaner = new RedisCacheCleaner(template, stringTemplate, nodeIdentity);
        ReflectionTestUtils.setField(cleaner, "cleanOnStartup", true);
        when(nodeIdentity.getNodeId()).thenReturn("node-local-001");
        // 路由 SCAN 默认空；stringTemplate.scan 返回类型需显式转型以匹配 Cursor<String>
        when(stringTemplate.scan(any(ScanOptions.class))).thenAnswer(inv -> cursorOf(List.of()));
    }

    /** 用迭代器伪造一个可 try-with-resources 的 Cursor */
    @SuppressWarnings("unchecked")
    private static Cursor<String> cursorOf(List<String> keys) {
        Iterator<String> it = keys.iterator();
        Cursor<String> cursor = mock(Cursor.class);
        when(cursor.hasNext()).thenAnswer(inv -> it.hasNext());
        when(cursor.next()).thenAnswer(inv -> it.next());
        return cursor;
    }

    /** 5,200 个 key：应产生 5,000 + 200 两批 UNLINK，且全程零 KEYS / 零批量 DEL */
    @Test
    @SuppressWarnings("unchecked")
    void onApplicationReadyScansAndUnlinksInBatches() {
        List<String> refreshKeys = new ArrayList<>();
        for (int i = 0; i < 5_200; i++) {
            refreshKeys.add("eim:refresh:k" + i);
        }
        when(template.scan(any(ScanOptions.class))).thenAnswer(inv -> {
            ScanOptions options = inv.getArgument(0);
            String pattern = options == null || options.getPattern() == null ? "" : options.getPattern();
            return pattern.startsWith("eim:refresh:") ? cursorOf(refreshKeys) : cursorOf(List.of());
        });
        List<Integer> unlinkSizes = new ArrayList<>();
        when(template.unlink(any(Collection.class))).thenAnswer(inv -> {
            Collection<String> batch = inv.getArgument(0);
            unlinkSizes.add(batch.size());
            return (long) batch.size();
        });

        cleaner.onApplicationReady();

        // 每个前缀类别各做一次 SCAN 游标遍历（类别会随功能增加，故不写死次数）
        verify(template, org.mockito.Mockito.atLeastOnce()).scan(any(ScanOptions.class));
        // unlink 批量在调用瞬间记录（ArgumentCaptor 存引用，batch.clear() 会污染已捕获值）
        assertEquals(List.of(5_000, 200), unlinkSizes);
        // 回归断言：清理路径绝不使用 KEYS / 批量 DEL
        verify(template, never()).keys(anyString());
        verify(template, never()).delete(anyCollection());
    }

    /** 键空间为空：不产生任何 UNLINK，也不报错 */
    @Test
    @SuppressWarnings("unchecked")
    void emptyKeyspaceSkipsUnlink() {
        // thenAnswer 延迟求值，避免 thenReturn 参数在打桩期间提前构造 Cursor
        when(template.scan(any(ScanOptions.class))).thenAnswer(inv -> cursorOf(List.of()));

        cleaner.onApplicationReady();

        verify(template, never()).unlink(anyCollection());
    }

    /** 节点路由只清理 value == 本 nodeId 的 key，其它节点的路由必须保留 */
    @Test
    @SuppressWarnings("unchecked")
    void nodeRoutesOnlyCleanLocalNode() {
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(stringTemplate.opsForValue()).thenReturn(valueOps);
        // 私聊路由：一条属于本节点，一条属于其它节点
        when(stringTemplate.scan(any(ScanOptions.class))).thenAnswer(inv -> {
            ScanOptions options = inv.getArgument(0);
            String pattern = options == null || options.getPattern() == null ? "" : options.getPattern();
            if (pattern.startsWith("im:private:user-node:")) {
                return cursorOf(List.of("im:private:user-node:alice", "im:private:user-node:bob"));
            }
            return cursorOf(List.of());
        });
        when(valueOps.get("im:private:user-node:alice")).thenReturn("node-local-001");
        when(valueOps.get("im:private:user-node:bob")).thenReturn("node-remote-999");
        when(template.scan(any(ScanOptions.class))).thenAnswer(inv -> cursorOf(List.of()));

        List<String> unlinked = new ArrayList<>();
        when(template.unlink(anyCollection())).thenAnswer(inv -> {
            Collection<String> batch = inv.getArgument(0);
            unlinked.addAll(batch);
            return (long) batch.size();
        });

        cleaner.onApplicationReady();

        assertEquals(List.of("im:private:user-node:alice"), unlinked);
    }

    /** 密聊会话与消息 key 必须全部清理，且用户偏好 pref 不在清理范围 */
    @Test
    @SuppressWarnings("unchecked")
    void secretChatKeysAreCleanedButPrefIsPreserved() {
        List<String> scannedPrefixes = new ArrayList<>();
        when(template.scan(any(ScanOptions.class))).thenAnswer(inv -> {
            ScanOptions options = inv.getArgument(0);
            String pattern = options == null || options.getPattern() == null ? "" : options.getPattern();
            scannedPrefixes.add(pattern);
            return cursorOf(List.of());
        });

        cleaner.onApplicationReady();

        assertEquals(1, scannedPrefixes.stream().filter(p -> p.equals("im:secret:session:*")).count());
        assertEquals(1, scannedPrefixes.stream().filter(p -> p.equals("im:secret:user-sessions:*")).count());
        assertEquals(1, scannedPrefixes.stream().filter(p -> p.equals("im:secret:msg:*")).count());
        assertEquals(1, scannedPrefixes.stream().filter(p -> p.equals("im:secret:session-msgs:*")).count());
        // pref 是用户配置，绝不能被启动清理掉
        assertEquals(0, scannedPrefixes.stream().filter(p -> p.startsWith("im:secret:pref:")).count());
    }
}
