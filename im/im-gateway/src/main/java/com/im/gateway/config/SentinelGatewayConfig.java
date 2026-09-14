package com.im.gateway.config;

import com.alibaba.csp.sentinel.adapter.gateway.common.SentinelGatewayConstants;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayParamFlowItem;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import com.alibaba.csp.sentinel.adapter.gateway.sc.SentinelGatewayFilter;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.BlockRequestHandler;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.GatewayCallbackManager;
import com.alibaba.csp.sentinel.adapter.gateway.sc.exception.SentinelGatewayBlockExceptionHandler;
import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.reactive.result.view.ViewResolver;
import java.util.*;

/**
 * Sentinel 网关配置类
 */
@Configuration
public class SentinelGatewayConfig {
    private final List<ViewResolver> viewResolvers;
    private final ServerCodecConfigurer serverCodecConfigurer;

    public SentinelGatewayConfig(ObjectProvider<List<ViewResolver>> viewResolversProvider,
                                 ServerCodecConfigurer serverCodecConfigurer) {
        this.viewResolvers = viewResolversProvider.getIfAvailable(Collections::emptyList);
        this.serverCodecConfigurer = serverCodecConfigurer;
    }

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public SentinelGatewayBlockExceptionHandler sentinelGatewayBlockExceptionHandler() {
        return new SentinelGatewayBlockExceptionHandler(viewResolvers, serverCodecConfigurer);
    }

    @Bean
    @Order(-1)
    public GlobalFilter sentinelGatewayFilter() {
        return new SentinelGatewayFilter();
    }

    @PostConstruct
    private void initGatewayRules() {
        initFlowRules();
        initDegradeRules();
        initBlockRequestHandler();
    }

    /**
     * 初始化流量规则
     */
    private void initFlowRules() {
        Set<GatewayFlowRule> rules = new HashSet<>();

        rules.add(new GatewayFlowRule("im-business")
                .setCount(100)
                .setIntervalSec(1)
        );

        rules.add(new GatewayFlowRule("im-business")
                .setCount(50)
                .setIntervalSec(1)
                .setBurst(10)
                .setParamItem(new GatewayParamFlowItem()
                        .setParseStrategy(SentinelGatewayConstants.PARAM_PARSE_STRATEGY_URL_PARAM)
                        .setFieldName("userId"))
        );

        rules.add(new GatewayFlowRule("login_route")
                .setCount(20)// 登录接口防刷，每秒最多 20 个请求
                .setIntervalSec(1)// 1 秒内最多 20 个请求
        );

        rules.add(new GatewayFlowRule("auth_route")
                .setCount(30)// 认证接口防刷，每秒最多 30 个请求
                .setIntervalSec(1)// 1 秒内最多 30 个请求
        );

        rules.add(new GatewayFlowRule("file_upload_route")
                .setCount(30)// 文件上传接口防刷，每秒最多 30 个请求
                .setIntervalSec(1)// 1 秒内最多 30 个请求
        );

        rules.add(new GatewayFlowRule("file_download_route")
                .setCount(30)// 文件下载接口防刷，每秒最多 30 个请求
                .setIntervalSec(1)// 1 秒内最多 30 个请求
        );

        rules.add(new GatewayFlowRule("websocket_route")
                .setCount(20000)// WebSocket 接口防刷，每秒最多 20000 个请求
                .setIntervalSec(1)// 1 秒内最多 20000 个请求
        );

        rules.add(new GatewayFlowRule("ai_route")
                .setCount(20)// AI 接口防刷，每秒最多 20 个请求
                .setIntervalSec(1)// 1 秒内最多 20 个请求
        );

        GatewayRuleManager.loadRules(rules);
    }

    /**
     * 初始化降级规则
     */
    private void initDegradeRules() {
        List<DegradeRule> rules = new ArrayList<>();

        DegradeRule degradeRule = new DegradeRule("im-business")
                .setGrade(RuleConstant.DEGRADE_GRADE_RT)
                .setCount(2000)// 平均响应时间超过 2000 毫秒，触发降级
                .setTimeWindow(10)// 10 秒内请求量超过 2000 次，触发降级
                .setMinRequestAmount(10)// 最小请量为 10 次
                .setSlowRatioThreshold(0.5);// 慢请求比例超过 50%，触发降级
        rules.add(degradeRule);

        DegradeRule authDegradeRule = new DegradeRule("auth_route")
                .setGrade(RuleConstant.DEGRADE_GRADE_EXCEPTION_RATIO)
                .setCount(0.5)// 异常比例超过 50%，触发降级
                .setTimeWindow(10)// 10 秒内异常比例超过 50%，触发降级
                .setMinRequestAmount(10);// 最小请量为 10 次
        rules.add(authDegradeRule);

        DegradeRule fileDegradeRule = new DegradeRule("file_upload_route")
                .setGrade(RuleConstant.DEGRADE_GRADE_EXCEPTION_COUNT)
                .setCount(5)// 异常次数超过 5 次，触发降级
                .setTimeWindow(10)// 10 秒内异常次数超过 5 次，触发降级
                .setMinRequestAmount(5);// 最小请量为 5 次
        rules.add(fileDegradeRule);

        DegradeRuleManager.loadRules(rules);
    }

    /**
     * 初始化阻塞请求处理程序
     */
    private void initBlockRequestHandler() {
        BlockRequestHandler blockRequestHandler = (serverWebExchange, throwable) -> {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("code", 429);
            result.put("message", "请求过于频繁，请稍后再试");
            result.put("timestamp", System.currentTimeMillis());
            result.put("path", serverWebExchange.getRequest().getURI().getPath());
            return ServerResponse.status(HttpStatus.TOO_MANY_REQUESTS)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(BodyInserters.fromValue(result));
        };
        GatewayCallbackManager.setBlockHandler(blockRequestHandler);
    }
}