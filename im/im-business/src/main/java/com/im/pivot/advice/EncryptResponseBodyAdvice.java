package com.im.pivot.advice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.common.crypto.EncryptedResponseBody;
import com.im.common.crypto.CryptoUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import java.util.HashMap;
import java.util.Map;

/**
 * 响应体加密拦截器
 * 自动加密标记了@EncryptedResponseBody注解的响应
 */
@Slf4j
@ControllerAdvice
@RequiredArgsConstructor
public class EncryptResponseBodyAdvice implements ResponseBodyAdvice<Object> {
    private final ObjectMapper objectMapper;

    /**
     * 支持的响应类型
     */
    @Override
    public boolean supports(MethodParameter returnType, Class<? extends org.springframework.http.converter.HttpMessageConverter<?>> converterType) {
        // 只处理标记了@EncryptedResponseBody注解的方法
        return returnType.hasMethodAnnotation(EncryptedResponseBody.class);
    }

    /**
     * 加密响应体
     */
    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType,
                                  MediaType selectedContentType, Class<? extends org.springframework.http.converter.HttpMessageConverter<?>> selectedConverterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        try {
            // 从request attribute中获取解密时使用的AES密钥
            HttpServletRequest servletRequest = ((ServletServerHttpRequest) request).getServletRequest();
            byte[] aesKey = (byte[]) servletRequest.getAttribute("decryptedAesKey");

            // 如果没有AES密钥，直接返回原响应
            if (aesKey == null) {
                log.warn("[响应加密] 未找到AES密钥，响应将不加密");
                return body;
            }

            // 将响应body转换为JSON字符串
            String bodyJson = objectMapper.writeValueAsString(body);

            // AES-GCM加密响应体
            String encryptedBody = CryptoUtils.aesEncrypt(bodyJson, aesKey);

            // 设置加密响应头
            response.getHeaders().add("X-Encrypted-Response", "true");
            response.getHeaders().setContentType(MediaType.APPLICATION_JSON);

            // 返回加密结构
            Map<String, Object> encryptedResponse = new HashMap<>();
            encryptedResponse.put("encryptedBody", encryptedBody);

            return encryptedResponse;

        } catch (Exception e) {
            log.error("[响应加密] 加密失败，降级为明文响应: {}", e.getMessage());
            return body;
        }
    }
}