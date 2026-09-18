package com.im.pivot.config;

import com.im.pivot.interceptor.JwtAuthInterceptor;
import com.im.pivot.interceptor.ResponseKeyInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web配置类
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {
    private final ResponseKeyInterceptor responseKeyInterceptor;
    private final JwtAuthInterceptor jwtAuthInterceptor;

    /**
     * 构造函数
     */
    public WebConfig(@Lazy ResponseKeyInterceptor responseKeyInterceptor,
                     @Lazy JwtAuthInterceptor jwtAuthInterceptor) {
        this.responseKeyInterceptor = responseKeyInterceptor;
        this.jwtAuthInterceptor = jwtAuthInterceptor;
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
        // 覆盖：聊天图片上传、文件传输全接口（upload/my-files/shared-files/delete/zip-contents/download）、
        // 头像/作品上传、备忘音频上传/下载（/api/bwl 全域均为个人数据）、朋友圈发帖（图片上传）；
        // 新增文件类接口时需同步登记路径。
        registry.addInterceptor(jwtAuthInterceptor)
                .addPathPatterns(
                        "/api/v1/files/**",
                        "/api/profile/avatar",
                        "/api/profile/works/**",
                        "/api/bwl/**",
                        "/api/pyq/post",
                        "/api/v1/monitor/**");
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