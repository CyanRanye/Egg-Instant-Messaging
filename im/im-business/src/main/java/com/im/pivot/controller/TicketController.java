package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.pivot.entity.User;
import com.im.pivot.repository.UserRepository;
import com.im.pivot.service.TicketService;
import com.im.common.result.R;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.HashMap;
import java.util.Map;

/**
 * 令牌授权控制器
 * EIM 用户登录后（网关已校验并注入 X-Username）调用生成 8 位临时令牌
 */
@Slf4j
@RestController
@RequestMapping("/api/tickets")
@RequiredArgsConstructor
public class TicketController {
    private final TicketService ticketService;
    private final UserRepository userRepository;

    /**
     * 生成 8 位授权令牌（30 秒有效，同用户单活跃）
     */
    @PostMapping("/generate")
    @EncryptedApi
    public R<Map<String, Object>> generate(
            @RequestHeader(value = "X-Username", required = false) String username) {
        Map<String, Object> response = new HashMap<>();

        if (username == null || username.trim().isEmpty()) {
            return R.unauthorized("未检测到登录用户");
        }

        User user = userRepository.findByUsername(username.trim()).orElse(null);
        if (user == null) {
            return R.unauthorized("用户不存在");
        }

        String ticket = ticketService.generate(user.getId());

        response.put("ticket", ticket);
        response.put("expiresIn", 30);
        return R.ok(response);
    }
}
