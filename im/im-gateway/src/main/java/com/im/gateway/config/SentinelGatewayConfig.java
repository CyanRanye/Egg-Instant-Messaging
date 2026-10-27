package com.im.gateway.config;

import com.alibaba.csp.sentinel.adapter.gateway.sc.SentinelGatewayFilter;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.BlockRequestHandler;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.GatewayCallbackManager;
import com.alibaba.csp.sentinel.adapter.gateway.sc.exception.SentinelGatewayBlockExceptionHandler;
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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Collection;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.datasource.Converter;
import com.alibaba.fastjson.JSON;

/**
 * Sentinel 网关配置类
 * 规则修改只需改 Nacos 上的 DataId，随推送热更新，无需重启网关
 * 本类仅负责：Block 异常处理器、Sentinel 全局过滤器、统一的 Block 响应体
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
    public GlobalFilter sentinelGatewayFilter() {
        // 顺序要求：IP黑名单(-200) → AuthGlobalFilter(-100) → Sentinel(-1)。
        // SentinelGatewayFilter 默认构造的 order 是 Integer.MIN_VALUE，会早于鉴权过滤器执行，
        // 此时 X-Username 尚未注入，按用户维度的 paramItem 规则会因参数为空而被跳过。
        // 注意：该 Filter 实现了 Ordered，Spring 排序时以 getOrder() 为准，
        //       在此方法上加 @Order 无效，必须通过构造参数指定 order。
        return new SentinelGatewayFilter(-1);
    }

    // SCA 不会为网关流控(gw-flow)规则类型自动注册 JSON 转换器，这里补齐对应 Bean
    @Bean("sentinel-json-gw-flow-converter")
    public Converter<String, Collection<GatewayFlowRule>> gwFlowJsonConverter() {
        return s -> JSON.parseArray(s, GatewayFlowRule.class);
    }

    @PostConstruct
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
