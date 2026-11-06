package com.im.pivot.util;

import com.github.benmanes.caffeine.cache.Cache;
import org.junit.jupiter.api.Test;
import org.lionsoul.ip2region.xdb.Searcher;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * IP 属地缓存测试：命中缓存、未收录占位、超过上限有界淘汰（不再整体清空）。
 */
class IpRegionUtilCacheTest {

    /** 库中广东深圳的记录（legacy 格式：国家|0|省|市|ISP） */
    private static final String GUANGDONG = "中国|0|广东|深圳|联通";
    /** 未收录 IP 的返回 */
    private static final String UNKNOWN = "0|0|0|0|0";

    private final AtomicInteger searchCalls = new AtomicInteger();

    /**
     * 用 mock 的 Searcher 统计「真正回源」的次数；容量可调，便于验证淘汰。
     */
    private IpRegionUtil newUtil(int cacheSize) throws Exception {
        Searcher searcher = mock(Searcher.class);
        when(searcher.search(anyString())).thenAnswer(invocation -> {
            searchCalls.incrementAndGet();
            String ip = invocation.getArgument(0);
            return "9.9.9.9".equals(ip) ? UNKNOWN : GUANGDONG;
        });
        IpRegionUtil util = new IpRegionUtil(cacheSize);
        ReflectionTestUtils.setField(util, "searcher", searcher);
        return util;
    }

    @Test
    void 同一IP重复查询只回源一次() throws Exception {
        IpRegionUtil util = newUtil(20_000);

        IpRegionUtil.IpLocation first = util.resolve("1.1.1.1");
        IpRegionUtil.IpLocation second = util.resolve("1.1.1.1");

        assertNotNull(first);
        assertEquals("广东", first.province());
        assertEquals("深圳", first.city());
        assertNotNull(second);
        assertEquals(first, second, "命中缓存时应返回同一份结果");
        assertEquals(1, searchCalls.get(), "第二次查询必须命中缓存，不再回源");
    }

    @Test
    void 未收录IP用占位缓存避免反复回源() throws Exception {
        IpRegionUtil util = newUtil(20_000);

        assertNull(util.resolve("9.9.9.9"));
        assertNull(util.resolve("9.9.9.9"));

        assertEquals(1, searchCalls.get(), "未收录 IP 应缓存 UNRESOLVED 占位，只回源一次");
    }

    @Test
    void 内网地址不查库也不进缓存() throws Exception {
        IpRegionUtil util = newUtil(20_000);

        assertNull(util.resolve("192.168.1.1"));
        assertEquals("局域网", util.getRegion("192.168.1.1"));
        assertEquals(0, searchCalls.get(), "内网地址不应触发离线库查询");
    }

    @Test
    void 超过容量后旧条目被淘汰而不是整体清空() throws Exception {
        // 容量 1：两条 IP 不可能同时留在缓存里
        IpRegionUtil util = newUtil(1);

        util.resolve("1.1.1.1");
        util.resolve("2.2.2.2");
        assertEquals(2, searchCalls.get());

        // Caffeine 的淘汰由维护任务异步完成，测试里主动触发一次清理后再断言
        cacheOf(util).cleanUp();
        assertEquals(1, cacheSizeOf(util), "缓存条目数不应超过容量上限");

        int before = searchCalls.get();
        util.resolve("1.1.1.1");
        util.resolve("2.2.2.2");

        assertTrue(searchCalls.get() > before,
                "容量 1 下两条 IP 不可能同时命中，至少一条需要重新回源（而不是整体清空后全量回源）");
    }

    @SuppressWarnings("unchecked")
    private static Cache<String, IpRegionUtil.IpLocation> cacheOf(IpRegionUtil util) {
        return (Cache<String, IpRegionUtil.IpLocation>) ReflectionTestUtils.getField(util, "cache");
    }

    private static long cacheSizeOf(IpRegionUtil util) {
        return cacheOf(util).estimatedSize();
    }
}
