package com.im.pivot.util;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 同类日志限流。
 *
 * <p>问题：认证失败（401）、需要人机验证（428）、请求过于频繁（429）都是
 * <b>客户端行为的常态结果</b>，代码里却按 warn/info 逐条输出。任何人循环 POST
 * 一个未登录接口，就能用几行 curl 把日志刷到把磁盘写满——不需要登录、不需要密码。</p>
 *
 * <p>做法：按「日志 key」做固定窗口计数，同一 key 每 {@code windowMs} 只放行一条，
 * 并在下一条里带上"这段时间被省略了多少条"。既保住可观测性（异常没有消失，
 * 只是被合并），又把写入量从「跟请求量线性」压成「跟时间线性」。</p>
 *
 * <p>key 由调用方给出，必须是<b>有限集合</b>（如异常消息），不要用请求 URI 或用户 ID，
 * 否则 key 数量随攻击流量增长，反而成了新的内存泄漏点。这里另加 {@link #MAX_KEYS}
 * 兜底，超过就直接整体清空——宁可丢一次统计，也不让静态 Map 无限膨胀。</p>
 */
public final class LogThrottle {

    /** key 数量上限，超过后整体清空（清空只会让下一条日志立即输出，不影响正确性） */
    private static final int MAX_KEYS = 512;

    private static final Map<String, Slot> SLOTS = new ConcurrentHashMap<>();

    private LogThrottle() {
    }

    /**
     * 申请一次输出机会。
     *
     * @param key      日志分类键，需为有限集合（建议直接用异常消息）
     * @param windowMs 窗口长度（毫秒）
     * @return {@code -1} 表示本次应当静默；
     *         {@code 0} 表示窗口内第一条，正常输出；
     *         {@code >0} 表示跨入新窗口，值为上一窗口内被省略的条数
     */
    public static int tryAcquire(String key, long windowMs) {
        long now = System.currentTimeMillis();
        if (SLOTS.size() > MAX_KEYS) {
            SLOTS.clear();
        }
        Slot slot = SLOTS.computeIfAbsent(key, k -> new Slot(now));
        synchronized (slot) {
            // 首次命中（logged=false）必须放行，否则每条日志都会被自己的窗口挡掉
            if (!slot.logged || now - slot.windowStart >= windowMs) {
                int suppressed = slot.logged ? slot.count : 0;
                slot.windowStart = now;
                slot.count = 0;
                slot.logged = true;
                return suppressed;
            }
            slot.count++;
            return -1;
        }
    }

    /** 清空所有窗口（仅测试使用） */
    public static void reset() {
        SLOTS.clear();
    }

    private static final class Slot {
        private long windowStart;
        private int count;
        /** 是否已经输出过一条（新槽位首条必须放行） */
        private boolean logged;

        private Slot(long windowStart) {
            this.windowStart = windowStart;
        }
    }
}
