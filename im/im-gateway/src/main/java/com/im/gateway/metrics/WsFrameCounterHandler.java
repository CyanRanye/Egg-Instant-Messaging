package com.im.gateway.metrics;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.handler.codec.http.websocketx.BinaryWebSocketFrame;
import io.netty.handler.codec.http.websocketx.CloseWebSocketFrame;
import io.netty.handler.codec.http.websocketx.PingWebSocketFrame;
import io.netty.handler.codec.http.websocketx.PongWebSocketFrame;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketFrame;
import io.netty.util.AttributeKey;

/**
 * 挂在每条连接末尾的帧计数器。
 *
 * <p>位置在 WebSocket 编解码器之后，所以 {@code channelRead} 拿到的是已经解好的
 * {@link WebSocketFrame}；出站方向从队尾往前传播，因此 {@code write} 也能看到每一帧。
 * 只做计数，不改写、不增删引用计数。</p>
 */
public class WsFrameCounterHandler extends ChannelDuplexHandler {

    /** 该连接是否已经看到过 WS 帧（用于统计升级成功的连接数） */
    private static final AttributeKey<Boolean> UPGRADED = AttributeKey.valueOf("im.ws.upgraded");

    private final WsFrameMetrics metrics;

    public WsFrameCounterHandler(WsFrameMetrics metrics) {
        this.metrics = metrics;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (msg instanceof WebSocketFrame frame) {
            markUpgraded(ctx);
            int size = frame.content() == null ? 0 : frame.content().readableBytes();
            if (frame instanceof TextWebSocketFrame || frame instanceof BinaryWebSocketFrame) {
                metrics.onDataIn(size);
            } else if (isControl(frame)) {
                metrics.onControlIn();
            }
        }
        super.channelRead(ctx, msg);
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        if (msg instanceof WebSocketFrame frame) {
            markUpgraded(ctx);
            int size = frame.content() == null ? 0 : frame.content().readableBytes();
            if (frame instanceof TextWebSocketFrame || frame instanceof BinaryWebSocketFrame) {
                metrics.onDataOut(size);
            } else if (isControl(frame)) {
                metrics.onControlOut();
            }
        }
        super.write(ctx, msg, promise);
    }

    private boolean isControl(WebSocketFrame frame) {
        return frame instanceof PingWebSocketFrame
                || frame instanceof PongWebSocketFrame
                || frame instanceof CloseWebSocketFrame;
    }

    private void markUpgraded(ChannelHandlerContext ctx) {
        Boolean seen = ctx.channel().attr(UPGRADED).get();
        if (seen == null) {
            ctx.channel().attr(UPGRADED).set(Boolean.TRUE);
            metrics.onUpgrade();
        }
    }
}
