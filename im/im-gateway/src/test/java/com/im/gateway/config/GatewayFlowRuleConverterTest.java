package com.im.gateway.config;

import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 网关限流规则转换器测试：验证 JSON 被转换为 Set（GatewayRuleManager 只接受 Set）。
 */
class GatewayFlowRuleConverterTest {

    private final GatewayFlowRuleConverter converter = new GatewayFlowRuleConverter();

    @Test
    void shouldConvertJsonArrayToSet() {
        String json = """
                [
                  {"resource":"im-business","count":100,"intervalSec":1},
                  {"resource":"im-business","count":50,"intervalSec":1}
                ]
                """;

        Set<GatewayFlowRule> rules = converter.convert(json);

        assertEquals(2, rules.size());
        assertEquals(100, rules.stream()
                .filter(r -> r.getCount() == 100)
                .findFirst()
                .orElseThrow()
                .getCount());
    }

    @Test
    void shouldReturnEmptySetOnInvalidJson() {
        assertTrue(converter.convert("not-a-json").isEmpty());
    }
}
