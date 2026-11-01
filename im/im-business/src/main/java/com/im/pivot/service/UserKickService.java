package com.im.pivot.service;

import com.im.pivot.monitor.SessionRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 顶号下发服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserKickService {

    /** 跨节点频道标识，对应 Redis channel websocket:cross-node:kick */
    public static final String HANDLER_TYPE = "kick";

    /** 关闭原因，前端据此展示提示 */
    public static final String REASON = "账号在其他设备登录";

    private final SessionRegistry sessionRegistry;
    private final RedisMessagePublisher publisher;
    private final RedisMessageSubscriber subscriber;

    /**
     * 订阅跨节点踢人事件
     */
    @PostConstruct
    public void subscribeCrossNode() {
        subscriber.registerHandler(HANDLER_TYPE, (msg, raw) -> {
            String targetUser = msg.getTargetUser();
            if (targetUser == null || targetUser.isBlank()) {
                return;
            }
            /**
             * 广播模式下每个节点都会收到，只有真正持有该账号连接的节点才会命中
             */
            int kicked = sessionRegistry.kickUser(targetUser, REASON);
            if (kicked > 0) {
                log.info("顶号：节点 {} 收到踢人事件，断开 {} 的 {} 条连接",
                        msg.getSenderNodeId(), targetUser, kicked);
            }
        });
    }

    /**
     * 将某个账号踢下线：本节点 + 其他节点。
     *
     * @param username    被顶号的账号
     * @param newDeviceId 新设备 ID，仅用于日志排查
     */
    public void kick(String username, String newDeviceId) {
        if (username == null || username.isBlank()) {
            return;
        }
        int local = sessionRegistry.kickUser(username, REASON);
        if (local > 0) {
            log.info("顶号：{} 在本节点断开 {} 条连接, 新设备={}", username, local, newDeviceId);
        }
        try {
            publisher.publishToUser(HANDLER_TYPE, username, newDeviceId == null ? "" : newDeviceId);
        } catch (Exception e) {
            /**
             * 跨节点通知失败不影响本地已完成的踢人
             */
            log.warn("顶号跨节点广播失败: username={}, error={}", username, e.getMessage());
        }
    }
}
