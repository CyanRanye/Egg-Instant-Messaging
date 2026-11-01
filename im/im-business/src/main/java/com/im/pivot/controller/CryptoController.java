package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.service.CryptoService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 加密基础设施控制器
 * 提供RSA公钥获取等加密相关接口
 */
@RestController
@RequestMapping("/api/crypto")
@RequiredArgsConstructor
public class CryptoController {
    private final CryptoService cryptoService;

    /**
     * 获取RSA公钥（JWK格式）
     * 前端使用此公钥加密请求体
     */
    @GetMapping("/publicKey")
    public R<Map<String, Object>> getPublicKey() {
        Map<String, Object> result = cryptoService.getPublicKey();
        if (Boolean.TRUE.equals(result.get("success"))) {
            return R.ok(result);
        }
        return R.fail(R.BAD_REQUEST, "公钥格式不支持", result);
    }
}
