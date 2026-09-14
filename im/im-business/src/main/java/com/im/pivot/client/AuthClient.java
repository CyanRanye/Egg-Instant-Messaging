package com.im.pivot.client;

import com.im.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import java.util.Map;

/**
 * 调用认证客户端
 */
@FeignClient(name = "im-auth", url = "${auth.service.url:}", primary = false)
public interface AuthClient {

    @PostMapping("/api/auth/login")
    R<Map<String, String>> login(@RequestBody Map<String, String> request,
                                 @RequestHeader("X-Internal-Secret") String internalSecret);

    @PostMapping("/api/auth/refreshToken")
    R<Map<String, String>> refresh(@RequestHeader("Authorization") String refreshToken);

    @PostMapping("/api/auth/validate")
    R<Map<String, Object>> validate(@RequestHeader("Authorization") String authHeader);
}