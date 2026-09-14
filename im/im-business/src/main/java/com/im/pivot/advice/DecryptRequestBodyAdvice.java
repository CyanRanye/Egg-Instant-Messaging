package com.im.pivot.advice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.common.crypto.EncryptedRequestBody;
import com.im.common.crypto.CryptoUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdvice;
import jakarta.servlet.http.HttpServletRequest;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.util.Map;

/**
 * 请求体解密拦截器
 * 自动解密标记了@EncryptedRequestBody注解的请求
 */
@Slf4j
@ControllerAdvice
@RequiredArgsConstructor
public class DecryptRequestBodyAdvice implements RequestBodyAdvice {
    private final PrivateKey privateKey;
    private final ObjectMapper objectMapper;

    /**
     * 支持的请求体类型
     */
    @Override
    public boolean supports(MethodParameter methodParameter, Type targetType,
                            Class<? extends HttpMessageConverter<?>> converterType) {
        // 只处理标记了@EncryptedRequestBody注解的方法
        return methodParameter.hasMethodAnnotation(EncryptedRequestBody.class);
    }

    /**
     * 解密请求体
     */
    @Override
    public HttpInputMessage beforeBodyRead(HttpInputMessage inputMessage, MethodParameter parameter,
                                           Type targetType, Class<? extends HttpMessageConverter<?>> converterType) throws IOException {
        String encryptedHeader = inputMessage.getHeaders().getFirst("X-Encrypted");

        // 如果请求标记为加密，则解密
        if ("true".equals(encryptedHeader)) {
            try {
                return new DecryptedHttpInputMessage(inputMessage, privateKey, objectMapper);
            } catch (Exception e) {
                throw new RuntimeException("请求体解密失败: " + e.getMessage(), e);
            }
        }

        return inputMessage;
    }

    /**
     * 解密请求体
     */
    @Override
    public Object afterBodyRead(Object body, HttpInputMessage inputMessage,
                                MethodParameter parameter, Type targetType,
                                Class<? extends HttpMessageConverter<?>> converterType) {
        return body;
    }

    /**
     * 处理空请求体
     */
    @Override
    public Object handleEmptyBody(@Nullable Object body, HttpInputMessage inputMessage,
                                  MethodParameter parameter, Type targetType,
                                  Class<? extends HttpMessageConverter<?>> converterType) {
        return body;
    }

    /**
     * 自定义HttpInputMessage实现，用于解密请求体
     */
    private static class DecryptedHttpInputMessage implements HttpInputMessage {
        private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(DecryptedHttpInputMessage.class);
        private final org.springframework.http.HttpHeaders headers;
        private final InputStream body;

        public DecryptedHttpInputMessage(HttpInputMessage inputMessage, PrivateKey privateKey,
                                         ObjectMapper objectMapper) throws Exception {
            this.headers = inputMessage.getHeaders();

            // 读取原始加密请求体
            byte[] rawBytes = inputMessage.getBody().readAllBytes();
            String encryptedJson = new String(rawBytes, StandardCharsets.UTF_8);

            // 解析加密结构
            Map<String, Object> encryptedRequest = objectMapper.readValue(
                    encryptedJson,
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {}
            );

            // 获取加密的AES密钥和加密的body
            String encryptedAesKeyBase64 = (String) encryptedRequest.get("encryptedAesKey");
            String encryptedBodyBase64 = (String) encryptedRequest.get("encryptedBody");

            if (encryptedAesKeyBase64 == null || encryptedBodyBase64 == null) {
                throw new IllegalArgumentException("加密请求体格式不正确");
            }

            // RSA私钥解密AES密钥
            String aesKeyJson = CryptoUtils.rsaDecrypt(encryptedAesKeyBase64, privateKey);
            byte[] aesKey = objectMapper.readValue(aesKeyJson, byte[].class);

            // AES解密body
            String decryptedBody = CryptoUtils.aesDecrypt(encryptedBodyBase64, aesKey);

            // 记录解密后的请求体
            //log.info("[解密报文] 解密后的请求体长度: {} bytes, 内容: {}", decryptedBody.length(), decryptedBody);

            // 将解密后的AES密钥存入request attribute，供响应加密复用
            HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).getRequest();
            request.setAttribute("decryptedAesKey", aesKey);

            // 设置解密后的body
            this.body = new ByteArrayInputStream(decryptedBody.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public InputStream getBody() {
            return body;
        }

        @Override
        public org.springframework.http.HttpHeaders getHeaders() {
            return headers;
        }
    }
}