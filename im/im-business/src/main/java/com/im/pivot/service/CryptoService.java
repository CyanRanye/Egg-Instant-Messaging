package com.im.pivot.service;

import java.util.Map;

/**
 * 加密基础设施服务：对外暴露 RSA 公钥（JWK 格式），前端用它加密请求体。
 */
public interface CryptoService {
    /**
     * 获取RSA公钥（JWK格式）；成功时带 success=true，失败时带 success=false 与 message
     */
    Map<String, Object> getPublicKey();
}
