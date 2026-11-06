package com.im.pivot.util;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.annotation.PostConstruct;
import org.lionsoul.ip2region.xdb.Searcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import java.io.InputStream;
import java.time.Duration;

/**
 * IP 属地查询工具（基于 ip2region 离线库）
 * 查询为纯内存二分查找（微秒级），结果按 IP 做缓存。
 * 完全离线，无外部 API 依赖，无次数限制。
 */
@Component
public class IpRegionUtil {
    private static final Logger log = LoggerFactory.getLogger(IpRegionUtil.class);

    /** 缓存条目上限：超出后由 Caffeine 按访问频率淘汰，不再整体清空 */
    private static final int CACHE_LIMIT = 20_000;
    /** 缓存条目空闲过期时间：长期不用的 IP 自然退场 */
    private static final Duration CACHE_EXPIRE = Duration.ofMinutes(30);

    /** 查询失败的缓存占位，避免未收录 IP 反复查库 */
    private static final IpLocation UNRESOLVED = new IpLocation(null, null, null, null, null);

    private Searcher searcher;
    private final Cache<String, IpLocation> cache;

    public IpRegionUtil() {
        this(CACHE_LIMIT);
    }

    /** 供测试用小容量缓存验证淘汰行为 */
    IpRegionUtil(int maximumSize) {
        this.cache = Caffeine.newBuilder()
                .maximumSize(Math.max(1, maximumSize))
                .expireAfterAccess(CACHE_EXPIRE)
                .build();
    }

    /**
     * 结构化 IP 属地。
     * country 为中国时 province/city 为中文行政区划；cityKey 仅在省市都可用时存在。
     */
    public record IpLocation(String country, String province, String city, String cityKey, String displayName) {
        public boolean isChina() {
            return "中国".equals(country);
        }
    }

    @PostConstruct
    public void init() {
        try (InputStream in = new ClassPathResource("ip2region.xdb").getInputStream()) {
            byte[] data = in.readAllBytes();
            searcher = Searcher.newWithBuffer(data);
            log.info("ip2region 离线库加载成功，数据大小 {} bytes", data.length);
        } catch (Exception e) {
            log.error("ip2region 离线库加载失败，IP 属地功能不可用", e);
        }
    }

    /**
     * 查询 IP 属地，如 "广东深圳"、"美国"。
     *
     * @param ip 客户端 IP（IPv4）
     * @return 省级属地字符串；IP 无效/查询失败返回 null；内网/保留地址返回 "局域网"
     */
    public String getRegion(String ip) {
        if (ip == null || ip.isBlank()) {
            return null;
        }
        if (!IpUtils.isPublicIpv4(ip)) {
            return "局域网";
        }
        IpLocation location = resolve(ip);
        if (location == null) {
            return null;
        }
        if (location.isChina()) {
            return location.province() == null ? "中国" : location.province();
        }
        return location.country();
    }

    /**
     * 解析 IP 为结构化属地（到市级），供登录异地检测使用。
     *
     * @return 公网 IPv4 且库中有记录时返回属地；内网/保留地址、IPv6、未收录 IP 返回 null
     */
    public IpLocation resolve(String ip) {
        if (ip == null || ip.isBlank() || !IpUtils.isPublicIpv4(ip)) {
            return null;
        }
        IpLocation cached = cache.getIfPresent(ip);
        if (cached != null) {
            return cached == UNRESOLVED ? null : cached;
        }
        IpLocation location = null;
        try {
            if (searcher != null) {
                location = parse(searcher.search(ip));
            }
        } catch (Exception e) {
            // 查询失败（如未收录的 IP 段），返回 null
        }
        /**
         * 未收录的 IP 也写入 UNRESOLVED 占位：Caffeine 有界淘汰 + 空闲过期，
         * 不会再出现「缓存满 → 整体清空 → 瞬间大量回源」的抖动
         */
        cache.put(ip, location == null ? UNRESOLVED : location);
        return location;
    }

    /**
     * ip2region 返回格式有两种：
     * - 新库 v4.xdb："国家|省份|城市|ISP|CN"，如 "中国|广西|南宁市|联通|CN"
     * - 老库格式  ："国家|区域|省份|城市|ISP"，如 "中国|0|广西|南宁市|联通"
     * 统一解析为国家/省/市；港澳台按要求输出"中国台湾/中国香港/中国澳门"。
     */
    private IpLocation parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String[] parts = raw.split("\\|");
        String countryRaw = parts.length > 0 ? parts[0].trim() : "";
        if (countryRaw.isEmpty() || "0".equals(countryRaw)) {
            return null;
        }
        // 库中港澳台可能直接出现在国家字段
        if (isHkMacauTaiwan(countryRaw)) {
            String name = normalizeHkMacauTaiwan(countryRaw);
            return new IpLocation("中国", name, null, null, name);
        }

        boolean legacy = parts.length > 1 && trimToNull(parts[1]) == null;
        int provinceIndex = legacy ? 2 : 1;
        int cityIndex = provinceIndex + 1;
        String provinceRaw = parts.length > provinceIndex ? trimToNull(parts[provinceIndex]) : null;
        String cityRaw = parts.length > cityIndex ? trimToNull(parts[cityIndex]) : null;

        if ("中国".equals(countryRaw)) {
            String province = provinceRaw == null ? null : normalizeProvince(provinceRaw);
            String city = cityRaw == null ? null : stripCitySuffix(cityRaw);
            String cityKey = province != null && city != null ? province + "|" + city : null;
            return new IpLocation("中国", province, city, cityKey, buildChinaDisplay(province, city));
        }

        String cityKey = provinceRaw != null && cityRaw != null ? provinceRaw + "|" + cityRaw : null;
        return new IpLocation(countryRaw, provinceRaw, cityRaw, cityKey,
                buildOverseasDisplay(countryRaw, provinceRaw, cityRaw));
    }

    private String buildChinaDisplay(String province, String city) {
        if (province == null) {
            return "中国";
        }
        if (city == null || city.equals(province)) {
            return province;
        }
        return province + " " + city;
    }

    private String buildOverseasDisplay(String country, String province, String city) {
        StringBuilder display = new StringBuilder(country);
        if (province != null && !"0".equals(province)) {
            display.append(' ').append(province);
        }
        if (city != null && !"0".equals(city)) {
            display.append(' ').append(city);
        }
        return display.toString();
    }

    /** 是否港澳台（含带行政区划后缀、带"中国"前缀的写法） */
    private boolean isHkMacauTaiwan(String name) {
        return name.startsWith("台湾") || name.startsWith("香港") || name.startsWith("澳门")
                || name.startsWith("中国台湾") || name.startsWith("中国香港") || name.startsWith("中国澳门");
    }

    /** 港澳台合规名称 */
    private String normalizeHkMacauTaiwan(String name) {
        if (name.contains("台")) return "中国台湾";
        if (name.contains("香")) return "中国香港";
        if (name.contains("澳")) return "中国澳门";
        return name;
    }

    private String normalizeProvince(String name) {
        String stripped = stripSuffix(name);
        if (isHkMacauTaiwan(stripped)) {
            return normalizeHkMacauTaiwan(stripped);
        }
        return stripped;
    }

    /** 去掉省级行政区划后缀，如 "广东省" -> "广东"、"广西壮族自治区" -> "广西" */
    private String stripSuffix(String name) {
        for (String suffix : new String[]{"维吾尔自治区", "壮族自治区", "回族自治区", "特别行政区", "自治区", "省", "市"}) {
            if (name.endsWith(suffix)) {
                return name.substring(0, name.length() - suffix.length());
            }
        }
        return name;
    }

    /** 去掉城市级后缀，如 "南宁市" -> "南宁"、"阿拉善盟" -> "阿拉善" */
    private String stripCitySuffix(String name) {
        String stripped = stripSuffix(name);
        for (String suffix : new String[]{"自治州", "地区", "盟"}) {
            if (stripped.endsWith(suffix)) {
                return stripped.substring(0, stripped.length() - suffix.length());
            }
        }
        return stripped;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() || "0".equals(trimmed) ? null : trimmed;
    }
}
