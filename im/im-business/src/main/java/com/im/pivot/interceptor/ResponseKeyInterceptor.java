package com.im.pivot.interceptor;

import com.im.common.crypto.CryptoUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import java.security.PrivateKey;

/**
 * 响应加密密钥拦截器
 * 从X-Response-Key请求头中解密出AES密钥，存入request attribute供响应加密使用
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ResponseKeyInterceptor implements HandlerInterceptor {
    private final PrivateKey privateKey;

    /**
     * 处理请求前拦截
     * 从X-Response-Key请求头中解密出AES密钥，存入request attribute供响应加密使用
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String encryptedResponseKey = request.getHeader("X-Response-Key");

        if (encryptedResponseKey != null && !encryptedResponseKey.isEmpty()) {
            try {
                // RSA私钥解密得到AES密钥
                String aesKeyJson = CryptoUtils.rsaDecrypt(encryptedResponseKey, privateKey);
                byte[] aesKey = new com.fasterxml.jackson.databind.ObjectMapper().readValue(aesKeyJson, byte[].class);
                request.setAttribute("decryptedAesKey", aesKey);
            } catch (Exception e) {
                log.warn("[响应密钥拦截] X-Response-Key解密失败: {}", e.getMessage());
            }
        }

        return true;
    }
}