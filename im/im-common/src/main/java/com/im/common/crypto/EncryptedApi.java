package com.im.common.crypto;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 加密API组合注解
 * 同时启用请求体解密和响应体加密
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@EncryptedRequestBody  // 包含请求体解密
@EncryptedResponseBody // 包含响应体加密
public @interface EncryptedApi {
}