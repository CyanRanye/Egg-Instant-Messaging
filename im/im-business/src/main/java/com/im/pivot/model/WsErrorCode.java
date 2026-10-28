package com.im.pivot.model;

/**
 * WebSocket 错误帧的 code 约定。
 *
 * <p>前端据此区分"可以重试"和"重试也没用"：</p>
 * <ul>
 *   <li>{@link #SERVER_BUSY} / {@link #SERVICE_UNAVAILABLE} / {@link #SEND_FAILED}：可重试，
 *       客户端保留消息并给出重试入口；</li>
 *   <li>{@link #BAD_REQUEST}：参数或权限问题，重试无意义。</li>
 * </ul>
 */
public final class WsErrorCode {

    private WsErrorCode() {
    }

    /** 参数缺失、非好友、不在群内等 */
    public static final String BAD_REQUEST = "BAD_REQUEST";

    /** MQ 通道反压拒绝：服务繁忙，可稍后重试 */
    public static final String SERVER_BUSY = "SERVER_BUSY";

    /** 消费端未就绪，暂时不具备落库能力 */
    public static final String SERVICE_UNAVAILABLE = "SERVICE_UNAVAILABLE";

    /** 已进入发送流程但 MQ 返回失败，可重试 */
    public static final String SEND_FAILED = "SEND_FAILED";
}
