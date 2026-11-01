package com.im.pivot.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

/**
 * 敏感词词表刷新订阅器
 * 收到任意节点的变更通知后，本节点从数据库重新加载词表并重建自动机。
 * 通知内容只用于日志追踪，刷新动作本身幂等，因此不解析内容、不区分是否自身发出。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SensitiveWordRefreshSubscriber implements MessageListener {
    private final SensitiveWordService sensitiveWordService;

    /**
     * 接收刷新事件并重建词表
     */
    @Override
    public void onMessage(Message message, byte[] pattern) {
        String payload = message.getBody() == null
                ? ""
                : new String(message.getBody(), StandardCharsets.UTF_8);
        log.info("[敏感词] 收到词表刷新通知 {}，开始重建本地词表", payload);
        sensitiveWordService.reload();
    }
}
