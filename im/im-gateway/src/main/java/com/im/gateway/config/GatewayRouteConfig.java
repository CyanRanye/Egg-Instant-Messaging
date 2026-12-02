package com.im.gateway.config;

import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 网关路由配置类
 * 配置机制说明（Java DSL 编程式路由）：
 * ─────────────────────────────────────────────────
 * 通过 RouteLocatorBuilder 的 Fluent API 链式构建路由表，
 * 每条路由由三个核心部分组成：
 *   1 .route("routeId", r -> r ... )  —— 路由 ID（唯一标识，用于日志/监控/规则关联）
 *   2 .predicate(...)                   —— 断言：匹配请求的条件（如路径、方法、Header 等）
 *   3 .filters(...)                     —— 过滤器：请求到达目标前的拦截处理（如鉴权、重试、改写）
 *   4 .uri(...)                         —— 目标 URI：请求转发目的地（lb:// 表示从 Nacos 负载均衡）
 * 请求处理流程：
 *   客户端请求 → Gateway → 按顺序匹配 .path() 断言
 *   → 匹配成功则执行 .filters() → 转发到 .uri() 指定的目标服务
 *   → 若所有路由都不匹配则返回 404
 * Sentinel 集成关联：
 *   路由 ID（如 "im-business"）会被 Sentinel 识别为受保护的资源名，
 *   在 SentinelGatewayConfig 中定义的 GatewayFlowRule 就是通过这些 ID
 *   绑定对应的限流/熔断规则的。
 * ─────────────────────────────────────────────────
 */
@Configuration
public class GatewayRouteConfig {

    /**
     * 使用 Java DSL（领域特定语言）定义路由规则，
     * 等同于在 application.yml 中配置 spring.cloud.gateway.routes，
     */
    @Bean
    public RouteLocator customRouteLocator(RouteLocatorBuilder builder) {
        return builder.routes()

                // =========================================================
                // 路由顺序
                // Spring Cloud Gateway 按 order 升序匹配，命中即停止
                // 具体接口路由(order 1~7)必须全部排在兜底的 /api/** 路由
                // (order 100)之前，否则会被 /api/** 抢先匹配，导致
                // login_route / auth_route / file_* / ai_route 这些独立路由
                // 及其在 Sentinel 中按路由 ID 配置的限流规则全部失效
                // 这里显式声明 order，确保路由顺序。
                // =========================================================

                // =========================================================
                // 路由 1：login_route（登录接口专用）
                // 从 im-business 中拆分，用于独立限流登录接口防刷
                // Sentinel 资源名: "login_route"
                // =========================================================
                .route("login_route", r -> r
                        .order(1)
                        .path("/api/users/login")
                        .filters(f -> f.stripPrefix(0))
                        .uri("lb://im"))

                // =========================================================
                // 路由 2：auth_route（认证授权接口）
                // Sentinel 资源名: "auth_route"
                // =========================================================
                .route("auth_route", r -> r
                        .order(2)
                        .path("/api/auth/**", "/api/auth/email/**")
                        .filters(f -> f.stripPrefix(0))
                        .uri("lb://im"))

                // =========================================================
                // 路由 3：file_upload_route（文件上传接口）
                // 添加请求头标记，后端可根据此 Header 做上传限流或日志标记
                // Sentinel 资源名: "file_upload_route"
                // =========================================================
                .route("file_upload_route", r -> r
                        .order(3)
                        .path("/api/v1/files/upload/**")
                        .filters(f -> f
                                .stripPrefix(0)
                                // 在转发给后端前插入自定义请求头
                                .setRequestHeader("X-Gateway-File", "upload"))
                        .uri("lb://im"))

                // =========================================================
                // 路由 4：file_download_route（文件下载接口）
                // Sentinel 资源名: "file_download_route"
                // =========================================================
                .route("file_download_route", r -> r
                        .order(4)
                        .path("/api/v1/files/download/**")
                        .filters(f -> f.stripPrefix(0))
                        .uri("lb://im"))

                // =========================================================
                // 路由 5：ai_route（AI 对话接口）
                // 独立路由以便精确控制 AI 接口的限流阈值
                // Sentinel 资源名: "ai_route"
                // =========================================================
                .route("ai_route", r -> r
                        .order(5)
                        .path("/api/ai/**")
                        .filters(f -> f.stripPrefix(0))
                        .uri("lb://im"))

                // =========================================================
                // 路由 6：client_package_download_route（客户端安装包公开下载）
                // 独立路由用于在网关侧按 QPS 限流（Sentinel 资源名与路由 ID 一致）。
                // 官网游客下载 PC / APP 安装包走此路由。
                // =========================================================
                .route("client_package_download_route", r -> r
                        .order(6)
                        .path("/api/public/client-packages/download")
                        .filters(f -> f.stripPrefix(0))
                        .uri("lb://im"))

                // =========================================================
                // 路由 7：uploads_route（上传资源访问）
                // 头像、文件等静态资源，不经过鉴权过滤器
                // Sentinel 资源名: "uploads_route"
                // =========================================================
                .route("uploads_route", r -> r
                        .order(7)
                        .path("/uploads/**")
                        .filters(f -> f.stripPrefix(0))
                        .uri("lb://im"))

                // =========================================================
                // 路由 8：im-business（通用业务接口，兜底路由）
                // 必须放在最后（order 最大），只接收未被上面具体路由匹配的
                // /api/** 请求；一旦提前，会吞掉所有具体路由。
                // Sentinel 资源名: "im-business"
                // =========================================================
                .route("im-business", r -> r
                        .order(100)
                        // 断言：匹配所有 /api/** 开头的请求
                        .path("/api/**")
                        .filters(f -> f
                                // stripPrefix(0)：不剥离路径前缀，原样透传
                                .stripPrefix(0)
                                // retry(6)：请求失败时自动重试最多 6 次
                                .retry(6))
                        // lb:// 表示从 Nacos 服务发现中按负载均衡策略调用 "im" 服务
                        .uri("lb://im"))

                .build();
    }
}