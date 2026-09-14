package com.im.auth.config;

import com.im.auth.interceptor.InternalSecretInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web MVC 配置：为 token 签发类端点注册内部共享密钥拦截器。
 * 仅 /api/auth/login 这一个无凭证签发端点的安全边界在 im-auth 侧；
 * validate/refreshToken/logout 等端点以 Token 本身作为凭证，不走内部密钥
 */
@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {
    private final InternalSecretInterceptor internalSecretInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(internalSecretInterceptor)
                .addPathPatterns(
                        "/api/auth/login");
    }
}
