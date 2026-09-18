package com.im.gateway.config;

import com.alibaba.cloud.nacos.NacosConfigManager;
import com.alibaba.nacos.api.exception.NacosException;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Sentinel 规则启动检查器
 * 限流/降级规则已改为从 Nacos 动态下发，若两个规则 DataId 不存在，网关会以"无规则"状态
 * 静默启动（失去全部保护）。本类在启动时强制校验这两个 DataId 是否存在，缺失则启动失败，
 * 并给出明确的修复指引，避免规则遗漏导致线上无保护。
 */
@Component
public class SentinelRuleStartupChecker implements ApplicationRunner {
    private static final String GROUP = "DEFAULT_GROUP";
    private static final long QUERY_TIMEOUT_MS = 3000;

    private final NacosConfigManager nacosConfigManager;

    public SentinelRuleStartupChecker(NacosConfigManager nacosConfigManager) {
        this.nacosConfigManager = nacosConfigManager;
    }

    @Override
    public void run(ApplicationArguments args) {
        checkExists("im-gateway-flow-rules.json", "限流");
        checkExists("im-gateway-degrade-rules.json", "降级");
    }

    private void checkExists(String dataId, String ruleLabel) {
        String content;
        try {
            content = nacosConfigManager.getConfigService().getConfig(dataId, GROUP, QUERY_TIMEOUT_MS);
        } catch (NacosException e) {
            throw new IllegalStateException("[Sentinel] 启动检查失败：无法从 Nacos 读取" + ruleLabel + "规则 " + dataId, e);
        }
        if (content == null || content.isBlank()) {
            throw new IllegalStateException("[Sentinel] 启动检查未通过：Nacos(命名空间 cyanranye) 中缺少" + ruleLabel + "规则配置 " + dataId
                    + "，网关将无规则保护。请在 Nacos 创建该 DataId(group=" + GROUP + ", type=json)并写入规则内容后重启。");
        }
    }
}
