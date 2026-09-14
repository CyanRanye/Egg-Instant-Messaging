package com.im.pivot.util;

import jakarta.annotation.PostConstruct;
import org.lionsoul.ip2region.xdb.Searcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import java.io.InputStream;
import java.util.concurrent.ConcurrentHashMap;

/**
 * IP 属地查询工具（基于 ip2region 离线库）
 * 查询为纯内存二分查找（微秒级），结果按 IP 做简单缓存。
 * 完全离线，无外部 API 依赖，无次数限制。
 */
@Component
public class IpRegionUtil {
    private static final Logger log = LoggerFactory.getLogger(IpRegionUtil.class);

    /** 缓存上限，超出后整体清空（简单策略，防止内存无限增长） */
    private static final int CACHE_LIMIT = 20000;

    private Searcher searcher;
    private final ConcurrentHashMap<String, String> cache = new ConcurrentHashMap<>();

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
     * @return 属地字符串；IP 无效/查询失败返回 null；内网/保留地址返回 "局域网"
     */
    public String getRegion(String ip) {
        if (ip == null || ip.isBlank()) {
            return null;
        }
        if (!IpUtils.isPublicIpv4(ip)) {
            return "局域网";
        }
        String cached = cache.get(ip);
        if (cached != null) {
            return cached.isEmpty() ? null : cached;
        }
        String region = null;
        try {
            if (searcher != null) {
                region = formatRegion(searcher.search(ip));
            }
        } catch (Exception e) {
            // 查询失败（如未收录的 IP 段），返回 null
        }
        if (cache.size() >= CACHE_LIMIT) {
            cache.clear();
        }
        cache.put(ip, region == null ? "" : region);
        return region;
    }

    /**
     * ip2region 返回格式有两种：
     * - 新库 v4.xdb："国家|省份|城市|ISP|CN"，如 "中国|广西|南宁市|联通|CN"（省份在 parts[1]）
     * - 老库格式  ："国家|区域|省份|城市|ISP"，如 "中国|0|广西|南宁市|联通"（区域为 0，省份在 parts[2]）
     * 统一整理为省级属地，如 "广西" / "美国"。直辖市（如 "北京市"）去后缀后为 "北京"。
     */
    private String formatRegion(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String[] parts = raw.split("\\|");
        String country = parts.length > 0 ? parts[0].trim() : "";
        if (country.isEmpty() || "0".equals(country)) {
            return null;
        }
        // 合规映射：库中港澳台可能出现在国家字段或省份字段，统一输出"中国台湾/中国香港/中国澳门"
        if (isHkMacauTaiwan(country)) {
            return normalizeHkMacauTaiwan(country);
        }
        if (!"中国".equals(country)) {
            return country;
        }
        // 兼容新老库格式：新库 parts[1] 即省份；老库 parts[1] 是区域占位（通常为 0），省份在 parts[2]
        String province = "0";
        if (parts.length > 1 && !parts[1].trim().isEmpty() && !"0".equals(parts[1].trim())) {
            province = parts[1].trim();
        } else if (parts.length > 2) {
            province = parts[2].trim();
        }
        if ("0".equals(province) || province.isEmpty()) {
            return "中国";
        }
        String name = stripSuffix(province);
        if (isHkMacauTaiwan(name)) {
            return normalizeHkMacauTaiwan(name);
        }
        return name;
    }

    /** 是否港澳台（含带行政区划后缀的写法） */
    private boolean isHkMacauTaiwan(String name) {
        return "台湾".equals(name) || "台湾省".equals(name)
                || "香港".equals(name) || "香港特别行政区".equals(name)
                || "澳门".equals(name) || "澳门特别行政区".equals(name);
    }

    /** 港澳台合规名称 */
    private String normalizeHkMacauTaiwan(String name) {
        if (name.startsWith("台湾")) return "中国台湾";
        if (name.startsWith("香港")) return "中国香港";
        if (name.startsWith("澳门")) return "中国澳门";
        return name;
    }

    /** 去掉行政区划后缀，如 "广东省" -> "广东"、"广西壮族自治区" -> "广西" */
    private String stripSuffix(String name) {
        for (String suffix : new String[]{"维吾尔自治区", "壮族自治区", "回族自治区", "特别行政区", "自治区", "省", "市"}) {
            if (name.endsWith(suffix)) {
                return name.substring(0, name.length() - suffix.length());
            }
        }
        return name;
    }
}
