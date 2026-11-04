package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * 加密基础设施服务：对外暴露 RSA 公钥（JWK 格式），前端用它加密请求体。
 */
@Service
@RequiredArgsConstructor
public class CryptoServiceImpl implements CryptoService {
    private final PublicKey publicKey;

    /** 获取 RSA 公钥。 */
    @Override
    public Map<String, Object> getPublicKey() {
        Map<String, Object> response = new HashMap<>();

        if (publicKey instanceof RSAPublicKey rsaPublicKey) {
            /**
             * 将模数和指数转换为Base64URL编码
             */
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
            return response;
        }

        response.put("success", false);
        response.put("message", "公钥格式不支持");
        return response;
    }

    /**
     * Base64URL编码（移除=填充，+→-，/→_，并移除前导零字节）
     * JWK格式要求n和e必须是无符号整数，不能有前导零
     */
    private String base64UrlEncode(byte[] data) {
        int startIndex = 0;
        while (startIndex < data.length && data[startIndex] == 0) {
            startIndex++;
        }
        if (startIndex == data.length) {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[0]);
        }
        byte[] trimmedData = new byte[data.length - startIndex];
        System.arraycopy(data, startIndex, trimmedData, 0, trimmedData.length);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(trimmedData);
    }
}
