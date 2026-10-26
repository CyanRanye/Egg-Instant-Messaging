package com.im.gateway.config;

import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.datasource.Converter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Sentinel 网关限流规则转换器：JSON → Set&lt;GatewayFlowRule&gt;
 *
 * GatewayRuleManager 的监听器签名是 Set&lt;GatewayFlowRule&gt;，注册时会 checkcast 成 Set；
 * 而 Sentinel 默认的 JSON 转换器产出 ArrayList，启动时抛
 * "class java.util.ArrayList cannot be cast to class java.util.Set"。
 * 这里显式转成 Set；使用条件：
 *   1. 数据源 data-type 必须为 custom（SentinelDataSourceHandler 只在 custom 时读取 converter-class）
 *   2. 数据源 converter-class 指定为本类
 */
public class GatewayFlowRuleConverter implements Converter<String, Set<GatewayFlowRule>> {
    private static final Logger log = LoggerFactory.getLogger(GatewayFlowRuleConverter.class);
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    @Override
    public Set<GatewayFlowRule> convert(String source) {
        try {
            List<GatewayFlowRule> rules = MAPPER.readValue(
                    source, new TypeReference<List<GatewayFlowRule>>() {
                    });
            return new HashSet<>(rules);
        } catch (JacksonException e) {
            // 规则内容非法时保持网关可用，仅打印错误（下次配置变更会重新加载）
            log.error("[Sentinel] 网关限流规则解析失败: {}", e.getMessage());
            return new HashSet<>();
        }
    }
}
