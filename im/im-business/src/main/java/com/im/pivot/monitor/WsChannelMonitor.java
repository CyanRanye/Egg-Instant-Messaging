package com.im.pivot.monitor;

/**
 * WebSocket 通道标识提供者。
 * 各端点 handler 实现本接口，提供端点路径；真实连接数由 {@link SessionRegistry}
 * 在各 handler 握手建立/关闭时统一按 sessionId 登记统计（不受账号去重、业务状态影响）。
 */
public interface WsChannelMonitor {

    /** 端点路径，如 /wss/chat */
    String channel();
}