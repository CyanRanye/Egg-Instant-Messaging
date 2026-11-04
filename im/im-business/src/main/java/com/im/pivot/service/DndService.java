package com.im.pivot.service;

/**
 * 勿扰模式状态。
 *
 * <p>勿扰开关由客户端持有（localStorage），但必须同步到服务端：开启勿扰后客户端会断开
 * 常驻的消息弹窗与语音信令连接，此时被叫在语音在线表里会表现为「离线」。
 * 若服务端不知道勿扰状态，主叫只会看到「对方不在线」，无法区分是没登录、还是刻意不接。</p>
 *
 * <p>按账号存储（跨设备一致）：任一设备开启勿扰，其它设备拨入同样按勿扰处理。
 * 读取失败一律 fail-open —— 状态查询失败不能把正常通话挡在门外。</p>
 */
public interface DndService {
    /** 设置或取消勿扰。写失败只记日志：勿扰是体验功能，不能阻断主流程 */
    void set(String username, boolean enabled);

    /**
     * 读取勿扰状态，异常时按未开启处理
     */
    boolean isDnd(String username);
}
