package com.im.pivot.log;

import com.alibaba.cloud.nacos.NacosConfigManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 读取各模块的文件日志开关。
 *
 * <p>每个模块的 {@code im.log.file-enabled} / {@code im.log.root} 写在它自己的 Nacos dataId 里，
 * 所以这里按模块分别读取：业务服务读 {@code im}，认证读 {@code im-auth}，网关读 {@code im-gateway}。
 * 读取失败（Nacos 不可达、超时、配置缺失）一律降级到本地判断，并如实标注来源，
 * 页面据此提示「当前是 Nacos 的真实值」还是「本地兜底值」，避免把兜底值当成线上配置。</p>
 *
 * <p>结果缓存 {@value #CACHE_TTL_MS} 毫秒：日志页会频繁刷新，不能每次请求都打一次 Nacos。</p>
 */
@Slf4j
@Component
public class LogSwitchProbe {

    private static final String GROUP = "DEFAULT_GROUP";

    /** Nacos 单次查询超时：页面要秒开，宁可降级也不要长等 */
    private static final int TIMEOUT_MS = 1500;

    /** 开关状态缓存时长 */
    private static final long CACHE_TTL_MS = 15_000L;

    /**
     * 本地硬编码兜底：Nacos 读不到时按此判断。
     * 与 nacos 配置示例里的默认值保持一致（文件日志默认关闭）。
     */
    private static final Map<LogModule, Boolean> LOCAL_FILE_ENABLED = Map.of(
            LogModule.BUSINESS, false,
            LogModule.AUTH, false,
            LogModule.GATEWAY, false);

    private static final String LOCAL_ROOT = "los";

    private final ObjectProvider<NacosConfigManager> nacosConfigManager;

    /** 本进程实际生效的开关（业务服务自己的值，兜底时比硬编码更准） */
    private final boolean selfFileEnabled;
    private final String selfRoot;

    private final Map<LogModule, CachedSwitch> cache = new ConcurrentHashMap<>();

    public LogSwitchProbe(ObjectProvider<NacosConfigManager> nacosConfigManager,
                          @Value("${im.log.file-enabled:false}") boolean selfFileEnabled,
                          @Value("${im.log.root:los}") String selfRoot) {
        this.nacosConfigManager = nacosConfigManager;
        this.selfFileEnabled = selfFileEnabled;
        this.selfRoot = selfRoot;
    }

    /**
     * 某模块的文件日志开关。
     *
     * @param fileEnabled 是否开启文件日志
     * @param root        该模块配置的日志根目录（未配置为 los）
     * @param source      {@code nacos} 表示读到的是配置中心真实值，{@code local} 表示本地兜底
     */
    public record LogSwitch(boolean fileEnabled, String root, String source) {

        public boolean fromNacos() {
            return "nacos".equals(source);
        }
    }

    private record CachedSwitch(LogSwitch value, long at) {
    }

    /**
     * 查询模块开关，带缓存
     */
    public LogSwitch probe(LogModule module) {
        long now = System.currentTimeMillis();
        CachedSwitch cached = cache.get(module);
        if (cached != null && now - cached.at() < CACHE_TTL_MS) {
            return cached.value();
        }
        LogSwitch value = read(module);
        cache.put(module, new CachedSwitch(value, now));
        return value;
    }

    private LogSwitch read(LogModule module) {
        NacosConfigManager manager = nacosConfigManager.getIfAvailable();
        if (manager == null) {
            return fallback(module);
        }
        String content;
        try {
            content = manager.getConfigService().getConfig(module.dataId(), GROUP, TIMEOUT_MS);
        } catch (Exception e) {
            log.debug("[日志查询] 读取 Nacos 开关失败，降级本地判断: dataId={}, err={}", module.dataId(), e.getMessage());
            return fallback(module);
        }
        if (content == null || content.isBlank()) {
            return fallback(module);
        }

        String enabled = yamlValue(content, "im", "log", "file-enabled");
        String root = yamlValue(content, "im", "log", "root");
        if (enabled == null) {
            // 配置项缺失也视为不可判定，走兜底，避免把"没配"误报成"关闭"
            return fallback(module);
        }
        return new LogSwitch(parseBoolean(enabled), blankToDefault(root, LOCAL_ROOT), "nacos");
    }

    private LogSwitch fallback(LogModule module) {
        boolean enabled = module == LogModule.BUSINESS
                ? selfFileEnabled
                : LOCAL_FILE_ENABLED.getOrDefault(module, false);
        String root = module == LogModule.BUSINESS ? blankToDefault(selfRoot, LOCAL_ROOT) : LOCAL_ROOT;
        return new LogSwitch(enabled, root, "local");
    }

    private static boolean parseBoolean(String raw) {
        String v = unquote(raw).trim();
        return "true".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v) || "1".equals(v);
    }

    private static String blankToDefault(String raw, String fallback) {
        if (raw == null) {
            return fallback;
        }
        String v = unquote(raw).trim();
        return v.isEmpty() ? fallback : v;
    }

    private static String unquote(String raw) {
        String v = raw.trim();
        if (v.length() >= 2) {
            char first = v.charAt(0);
            char last = v.charAt(v.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return v.substring(1, v.length() - 1);
            }
        }
        return v;
    }

    /**
     * 取 {@code a.b.c} 形式的标量值。
     *
     * <p>刻意不引入 YAML 解析器：这里只需要读两个固定路径的标量，
     * 而 Nacos 配置里存在项目自定义结构，引第三方解析反而增加依赖与失败面。
     * 支持的写法足以覆盖全部配置示例：缩进嵌套、行尾注释、单双引号。</p>
     *
     * @return 标量原文（未去引号），路径不存在返回 null
     */
    static String yamlValue(String yaml, String... path) {
        List<Integer> indents = new ArrayList<>();
        List<String> keys = new ArrayList<>();

        for (String rawLine : yaml.split("\\R")) {
            String line = stripComment(rawLine);
            if (line.isBlank()) {
                continue;
            }
            int indent = leadingSpaces(line);
            String trimmed = line.trim();

            // 同一缩进或更浅的缩进意味着上一层的键已经结束
            while (!indents.isEmpty() && indents.get(indents.size() - 1) >= indent) {
                indents.remove(indents.size() - 1);
                keys.remove(keys.size() - 1);
            }

            int colon = trimmed.indexOf(':');
            if (colon <= 0) {
                // 不是 key: value（例如列表项 "- xxx"），与目标路径无关
                continue;
            }
            String key = trimmed.substring(0, colon).trim();
            String value = trimmed.substring(colon + 1).trim();

            if (value.isEmpty()) {
                // 父节点，入栈后继续往下找
                indents.add(indent);
                keys.add(key);
                continue;
            }

            if (matches(keys, key, path)) {
                return unquote(value);
            }
        }
        return null;
    }

    private static boolean matches(List<String> parentKeys, String leafKey, String[] path) {
        if (parentKeys.size() != path.length - 1) {
            return false;
        }
        for (int i = 0; i < parentKeys.size(); i++) {
            if (!parentKeys.get(i).equals(path[i])) {
                return false;
            }
        }
        return leafKey.equals(path[path.length - 1]);
    }

    /** 去掉 YAML 行尾注释：{@code #} 前必须是空白，且不处理引号内的内容（本项目配置不涉及） */
    private static String stripComment(String line) {
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) == '#' && (i == 0 || Character.isWhitespace(line.charAt(i - 1)))) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    private static int leadingSpaces(String line) {
        int i = 0;
        while (i < line.length() && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) {
            i++;
        }
        return i;
    }
}
