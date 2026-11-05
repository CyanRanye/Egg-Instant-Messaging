package com.im.pivot.util;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 市级 IP 属地解析测试
 */
public class IpRegionCityTest {

    private final IpRegionUtil util = new IpRegionUtil();

    @BeforeEach
    public void setUp() {
        util.init();
    }

    @Test
    public void resolvesNanningCity() {
        IpRegionUtil.IpLocation location = util.resolve("116.252.0.1");
        assertNotNull(location);
        assertEquals("中国", location.country());
        assertEquals("广西", location.province());
        assertEquals("南宁", location.city());
        assertEquals("广西|南宁", location.cityKey());
        assertEquals("广西 南宁", location.displayName());
    }

    @Test
    public void resolvesShanghaiCity() {
        IpRegionUtil.IpLocation location = util.resolve("101.80.0.1");
        assertNotNull(location);
        assertEquals("上海", location.province());
        assertEquals("上海", location.city());
        assertEquals("上海", location.displayName());
    }

    @Test
    public void resolvesHongKongWithoutCity() {
        IpRegionUtil.IpLocation location = util.resolve("101.78.128.1");
        assertNotNull(location);
        assertEquals("中国", location.country());
        assertEquals("中国香港", location.province());
        assertNull(location.city());
        assertNull(location.cityKey());
        assertEquals("中国香港", location.displayName());
    }

    @Test
    public void ignoresNonPublicIp() {
        assertNull(util.resolve("192.168.1.1"));
        assertNull(util.resolve("127.0.0.1"));
        assertEquals("局域网", util.getRegion("192.168.1.1"));
    }

    @Test
    public void keepsProvinceDisplayForExistingCallers() {
        assertEquals("广西", util.getRegion("116.252.0.1"));
        assertEquals("上海", util.getRegion("101.80.0.1"));
        assertEquals("中国香港", util.getRegion("101.78.128.1"));
        assertEquals("北京", util.getRegion("114.247.0.1"));
    }
}
