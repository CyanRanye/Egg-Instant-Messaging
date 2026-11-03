package com.im.pivot.config;

import com.im.pivot.interceptor.AdminAuthInterceptor;
import com.im.pivot.interceptor.JwtAuthInterceptor;
import com.im.pivot.interceptor.ResponseKeyInterceptor;
import com.im.pivot.security.CurrentAdminArgumentResolver;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Web配置类
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {
    private final ResponseKeyInterceptor responseKeyInterceptor;
    private final JwtAuthInterceptor jwtAuthInterceptor;
    private final AdminAuthInterceptor adminAuthInterceptor;
    private final CurrentAdminArgumentResolver currentAdminArgumentResolver;

    /**
     * 构造函数
     */
    public WebConfig(@Lazy ResponseKeyInterceptor responseKeyInterceptor,
                     @Lazy JwtAuthInterceptor jwtAuthInterceptor,
                     @Lazy AdminAuthInterceptor adminAuthInterceptor,
                     CurrentAdminArgumentResolver currentAdminArgumentResolver) {
        this.responseKeyInterceptor = responseKeyInterceptor;
        this.jwtAuthInterceptor = jwtAuthInterceptor;
        this.adminAuthInterceptor = adminAuthInterceptor;
        this.currentAdminArgumentResolver = currentAdminArgumentResolver;
    }

    /**
     * 注册 {@code @CurrentAdmin} 参数解析器
     */
    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(currentAdminArgumentResolver);
    }

    /**
     * 接口拦截器
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(responseKeyInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns("/api/auth/email/**");

        // 文件类接口业务层 JWT 自验：文件上传/下载直接信任 X-Username 头（网关注入），
        // 直连业务端口可伪造，故业务层必须自验 Authorization（fail-closed）。
        // 覆盖：聊天图片上传、文件传输全接口（upload/my-files/shared-files/delete/download）、
        // 头像/作品上传、广场发帖（图片/语音上传）；
        // 新增文件类接口时需同步登记路径
        registry.addInterceptor(jwtAuthInterceptor)
                .addPathPatterns(
                        "/api/v1/files/**",
                        "/api/profile/avatar",
                        "/api/profile/works/**",
                        "/api/plaza/post/publish",
                        "/api/v1/monitor/**");

        // 管理端统一鉴权：/api/admin/** 必须是超级管理员；登录接口本身不要求已认证。
        // 新增管理接口时只要挂到这个前缀下，就自动获得鉴权与角色校验。
        registry.addInterceptor(adminAuthInterceptor)
                .addPathPatterns("/api/admin/**")
                .excludePathPatterns("/api/admin/users/login");
    }

    /**
     * 添加跨域映射
     */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/uploads/**")
                .allowedOrigins("*")
                .allowedMethods("*");
    }
}