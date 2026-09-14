package com.im.pivot.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPrivateCrtKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;

/**
 * RSA密钥配置类
 */
@Configuration
public class RsaKeyConfig {
    // RSA私钥（PKCS#8格式的Base64字符串）
    @Value("${rsa-key.private-key}")
    private String privateKeyBase64;

    /**
     * 解析PKCS#8格式私钥（纯Java标准库实现）
     */
    @Bean
    public PrivateKey privateKey() throws Exception {
        // Base64解码（去除换行等空白字符，兼容Nacos yml中单行或多行写法）
        byte[] keyBytes = Base64.getDecoder().decode(privateKeyBase64.replaceAll("\\s", ""));

        // 使用PKCS8EncodedKeySpec解析
        PKCS8EncodedKeySpec keySpec = new PKCS8EncodedKeySpec(keyBytes);
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");

        return keyFactory.generatePrivate(keySpec);
    }

    /**
     * 从私钥派生公钥
     */
    @Bean
    public PublicKey publicKey(PrivateKey privateKey) throws Exception {
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");

        // 获取私钥的CRT规格（包含公钥信息）
        RSAPrivateCrtKeySpec privateSpec =
                keyFactory.getKeySpec(privateKey, RSAPrivateCrtKeySpec.class);

        // 构建公钥规格
        RSAPublicKeySpec publicSpec = new RSAPublicKeySpec(
                privateSpec.getModulus(),
                privateSpec.getPublicExponent()
        );

        return keyFactory.generatePublic(publicSpec);
    }

    /**
     * 密钥对对象
     */
    @Bean
    public KeyPair keyPair(PrivateKey privateKey, PublicKey publicKey) {
        return new KeyPair(publicKey, privateKey);
    }
}