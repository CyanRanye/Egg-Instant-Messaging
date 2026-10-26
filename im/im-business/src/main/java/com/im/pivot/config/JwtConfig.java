package com.im.pivot.config;

import com.im.common.jwt.JwtVerifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 业务层本地验签配置
 * 密钥与 im-auth 签发侧一致，WS 握手与文件/AI 等接口直接在进程内校验，不再调用 im-auth。
 */
@Configuration
public class JwtConfig {
    @Bean
    public JwtVerifier jwtVerifier(@Value("${jwt.secret-key}") String secretKey) {
        return new JwtVerifier(secretKey);
    }
}
