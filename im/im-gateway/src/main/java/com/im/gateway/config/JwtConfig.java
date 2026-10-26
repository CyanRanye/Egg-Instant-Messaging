package com.im.gateway.config;

import com.im.common.jwt.JwtVerifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 网关本地验签配置
 * 密钥与 im-auth 签发侧一致，网关在入口直接完成 HTTP/WS 鉴权。
 */
@Configuration
public class JwtConfig {
    @Bean
    public JwtVerifier jwtVerifier(@Value("${jwt.secret-key}") String secretKey) {
        return new JwtVerifier(secretKey);
    }
}
