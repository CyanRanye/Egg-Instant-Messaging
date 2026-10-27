package com.im.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.web.reactive.result.view.ViewResolver;

import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * SentinelGatewayConfig 单元测试：验证 Sentinel 全局过滤器的执行顺序。
 *
 * SentinelGatewayFilter 实现了 Ordered，Spring 排序时以 getOrder() 为准，
 * 在 @Bean 方法上标注 @Order 不会生效；必须通过构造参数指定 order。
 * 顺序需晚于 AuthGlobalFilter(-100)，否则验签注入的 X-Username 尚不存在，
 * 按用户维度的 paramItem 限流规则会因参数为空而被跳过。
 */
class SentinelGatewayConfigTest {

    @Test
    @SuppressWarnings("unchecked")
    void sentinelFilterShouldRunAfterAuthFilter() {
        ObjectProvider<List<ViewResolver>> viewResolversProvider = mock(ObjectProvider.class);
        when(viewResolversProvider.getIfAvailable(any(Supplier.class)))
                .thenReturn(Collections.emptyList());

        SentinelGatewayConfig config = new SentinelGatewayConfig(
                viewResolversProvider, mock(ServerCodecConfigurer.class));

        GlobalFilter filter = config.sentinelGatewayFilter();

        assertInstanceOf(Ordered.class, filter);
        assertEquals(-1, ((Ordered) filter).getOrder(),
                "Sentinel 过滤器必须晚于 AuthGlobalFilter(-100)，早于默认 order 的转发过滤器");
    }
}
