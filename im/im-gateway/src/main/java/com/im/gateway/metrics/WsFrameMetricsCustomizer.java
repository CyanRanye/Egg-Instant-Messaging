package com.im.gateway.metrics;

import org.springframework.boot.reactor.netty.NettyReactiveWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.stereotype.Component;

/**
 * 把帧计数器挂到 Netty 的每条连接上。
 *
 */
@Component
public class WsFrameMetricsCustomizer implements WebServerFactoryCustomizer<NettyReactiveWebServerFactory> {

    private static final String HANDLER_NAME = "imWsFrameMetrics";

    private final WsFrameMetrics metrics;

    public WsFrameMetricsCustomizer(WsFrameMetrics metrics) {
        this.metrics = metrics;
    }

    @Override
    public void customize(NettyReactiveWebServerFactory factory) {
        factory.addServerCustomizers(server -> server.doOnConnection(connection -> {
            try {
                if (connection.channel().pipeline().get(HANDLER_NAME) == null) {
                    connection.addHandlerLast(HANDLER_NAME, new WsFrameCounterHandler(metrics));
                }
            } catch (RuntimeException ignored) {
                // 加不上只是丢指标，不能影响连接建立
            }
        }));
    }
}
