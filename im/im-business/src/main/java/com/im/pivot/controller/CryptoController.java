package com.im.pivot.controller;

import com.im.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * 加密基础设施控制器
 * 提供RSA公钥获取等加密相关接口
 */
@RestController
@RequestMapping("/api/crypto")
@RequiredArgsConstructor
public class CryptoController {
    private final PublicKey publicKey;

    /**
     * 获取RSA公钥（JWK格式）
     * 前端使用此公钥加密请求体
     */
    @GetMapping("/publicKey")
    public R<Map<String, Object>> getPublicKey() {
        Map<String, Object> response = new HashMap<>();
        
        if (publicKey instanceof RSAPublicKey) {
            RSAPublicKey rsaPublicKey = (RSAPublicKey) publicKey;
            
            // 将模数和指数转换为Base64URL编码
            String n = base64UrlEncode(rsaPublicKey.getModulus().toByteArray());
            String e = base64UrlEncode(rsaPublicKey.getPublicExponent().toByteArray());
            
            Map<String, Object> jwk = new HashMap<>();
            jwk.put("kty", "RSA");
            jwk.put("n", n);
            jwk.put("e", e);
            jwk.put("alg", "RSA-OAEP-256");
            jwk.put("use", "enc");
            
            response.put("success", true);
            response.put("key", jwk);
            return R.ok(response);
        } else {
            response.put("success", false);
            response.put("message", "公钥格式不支持");
            return R.fail(R.BAD_REQUEST, "公钥格式不支持", response);
        }
    }
    /**
     * Base64URL编码（移除=填充，+→-，/→_，并移除前导零字节）
     * JWK格式要求n和e必须是无符号整数，不能有前导零
     */
    private String base64UrlEncode(byte[] data) {
        // 移除前导零字节（BigInteger.toByteArray()会为正数添加前导零）
        int startIndex = 0;
        while (startIndex < data.length && data[startIndex] == 0) {
            startIndex++;
        }
        // 如果全是零，返回空数组的编码
        if (startIndex == data.length) {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[0]);
        }
        // 截取有效部分
        byte[] trimmedData = new byte[data.length - startIndex];
        System.arraycopy(data, startIndex, trimmedData, 0, trimmedData.length);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(trimmedData);
    }
}