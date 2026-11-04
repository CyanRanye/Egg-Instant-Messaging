package com.im.pivot.service;

/**
 * 顶号下发服务
 */
public interface UserKickService {
    /** 跨节点频道标识，对应 Redis channel websocket:cross-node:kick */
    static final String HANDLER_TYPE = "kick";

    /** 关闭原因，前端据此展示提示 */
    static final String REASON = "账号在其他设备登录";

    /**
     * 订阅跨节点踢人事件
     */
    void subscribeCrossNode();

    /**
     * 将某个账号踢下线：本节点 + 其他节点。
     *
     * @param username    被顶号的账号
     * @param newDeviceId 新设备 ID，仅用于日志排查
     */
    void kick(String username, String newDeviceId);
}
