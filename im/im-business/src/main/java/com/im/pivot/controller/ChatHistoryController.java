package com.im.pivot.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

/**
 * 世界聊天历史控制器
 */
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatHistoryController {
    private static final String WORLD_CHAT_KEY = "world:chat:messages";
    private final RedisTemplate<String, Object> redisTemplate;

    @GetMapping("/history")
    public List<Object> getChatHistory(
            @RequestParam(defaultValue = "0") long offset,
            @RequestParam(defaultValue = "50") long limit) {
        // 从Redis获取历史消息
        return redisTemplate.opsForList().range(WORLD_CHAT_KEY, offset, offset + limit - 1);
    }
}