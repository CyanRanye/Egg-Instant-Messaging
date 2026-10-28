package com.im.pivot.config;

import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;

/**
 * WebSocket 应用层心跳。
 *
 * <p>Tomcat 的 {@code maxSessionIdleTimeout} 按“最后一次读写”计时：
 * 世界频道没人说话时，所有连接都会在 10 分钟后被容器断开。客户端每 8 分钟
 * 发一次 {@value #PING} 维持活跃，服务端只回 pong，不广播、不落库。</p>
 *
 * <p>选一个不可能与聊天内容冲突的字符串而不是 JSON，是为了在世界频道这种
 * “纯文本协议”上也能一眼识别——用户发消息前会被前端 2K 字上限和 XSS 过滤挡住，
 * 不会手打出 {@code __ping__}。</p>
 */
public final class WsHeartbeat {

    /** 客户端心跳帧内容 */
    public static final String PING = "__ping__";

    /** 服务端心跳应答；前端按 type 过滤，不会渲染成聊天消息 */
    public static final String PONG = "{\"type\":\"pong\"}";

    private WsHeartbeat() {
    }

    public static boolean isPing(String payload) {
        return payload != null && PING.equals(payload.trim());
    }

    /**
     * 回复 pong。必须与 {@code sendJson} / 扇出 worker 的写操作串行化，
     * 否则会和 Tomcat 的阻塞写并发冲突。
     */
    public static void reply(WebSocketSession session) throws IOException {
        synchronized (session) {
            session.sendMessage(new TextMessage(PONG));
        }
    }
}
