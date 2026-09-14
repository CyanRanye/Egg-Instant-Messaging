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
                // 路由 1：im-business（通用业务接口，覆盖面最广）
                // 注意：该路由必须定义在其他具体路由之前，
                // 因为 Spring Cloud Gateway 按路由注册顺序匹配，
                // 一旦匹配成功就不再继续匹配后续路由。
                // Sentinel 资源名: "im-business"
                // =========================================================
                .route("im-business", r -> r
                        // 断言：匹配所有 /api/** 和 /news/** 开头的请求
                        .path("/api/**", "/news/**")
                        .filters(f -> f
                                // stripPrefix(0)：不剥离路径前缀，原样透传
                                .stripPrefix(0)
                                // retry(6)：请求失败时自动重试最多 6 次
                                .retry(6))
                        // lb:// 表示从 Nacos 服务发现中按负载均衡策略调用 "im" 服务
                        .uri("lb://im"))

                // =========================================================
                // 路由 2：login_route（登录接口专用）
                // 从 im-business 中拆分，用于独立限流登录接口防刷
                // 必须定义在 im-business 之前，否则会被 /api/** 抢先匹配
                // Sentinel 资源名: "login_route"
                // =========================================================
                .route("login_route", r -> r
                        .path("/api/users/login")
                        .filters(f -> f.stripPrefix(0))
                        .uri("lb://im"))

                // =========================================================
                // 路由 3：auth_route（认证授权接口）
                // Sentinel 资源名: "auth_route"
                // =========================================================
                .route("auth_route", r -> r
                        .path("/api/auth/**", "/api/auth/email/**")
                        .filters(f -> f.stripPrefix(0))
                        .uri("lb://im"))

                // =========================================================
                // 路由 3：file_upload_route（文件上传接口）
                // 添加请求头标记，后端可根据此 Header 做上传限流或日志标记
                // Sentinel 资源名: "file_upload_route"
                // =========================================================
                .route("file_upload_route", r -> r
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
                        .path("/api/v1/files/download/**")
                        .filters(f -> f.stripPrefix(0))
                        .uri("lb://im"))

                // =========================================================
                // 路由 5：websocket_route（WebSocket 长连接）
                // 使用 lb:wss:// 协议前缀，表示 WebSocket 协议的负载均衡策略
                // Sentinel 资源名: "websocket_route"
                // =========================================================
                .route("websocket_route", r -> r
                        .path("/wss/**")
                        .filters(f -> f.stripPrefix(0))
                        .uri("lb:wss://im"))

                // =========================================================
                // 路由 6：uploads_route（上传资源访问）
                // 头像、文件等静态资源，不经过鉴权过滤器
                // Sentinel 资源名: "uploads_route"
                // =========================================================
                .route("uploads_route", r -> r
                        .path("/uploads/**")
                        .filters(f -> f.stripPrefix(0))
                        .uri("lb://im"))

                // =========================================================
                // 路由 7：ai_route（AI 对话接口）
                // 独立路由以便精确控制 AI 接口的限流阈值
                // Sentinel 资源名: "ai_route"
                // =========================================================
                .route("ai_route", r -> r
                        .path("/api/ai/**")
                        .filters(f -> f.stripPrefix(0))
                        .uri("lb://im"))

                .build();
    }
}