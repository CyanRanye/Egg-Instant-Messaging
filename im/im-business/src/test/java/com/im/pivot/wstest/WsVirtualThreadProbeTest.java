package com.im.pivot.wstest;

import com.alibaba.cloud.nacos.NacosConfigAutoConfiguration;
import com.alibaba.cloud.nacos.NacosServiceAutoConfiguration;
import com.alibaba.cloud.nacos.discovery.NacosDiscoveryAutoConfiguration;
import com.alibaba.cloud.nacos.registry.NacosServiceRegistryAutoConfiguration;
import org.apache.rocketmq.spring.autoconfigure.RocketMQAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 探测所有 WSS 端点的 WebSocket 回调线程类型。
 * 作用在 ProtocolHandler 上，WebSocket 帧回调是否也走虚拟线程需要实测确认。
 *
 * 本测试不加载真实业务上下文（不依赖 Nacos/MySQL/Redis/RocketMQ），
 * 只启动一个最小 Spring Boot + Tomcat + Spring WebSocket 环境，
 * 用与生产相同的方式注册 9 个 /wss/* 端点，然后真实建连、发消息，
 * 在 afterConnectionEstablished / handleTextMessage 中采集当前线程信息。
 *
 * 同时探测一个普通 HTTP 接口，用于区分：
 *   - 虚拟线程配置根本没生效
 *   - 只是 WebSocket 回调没走虚拟线程
 */
@SpringBootTest(
        classes = WsVirtualThreadProbeTest.ProbeApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.config.name=ws-virtual-thread-probe",
                "spring.threads.virtual.enabled=true",
                "spring.cloud.nacos.config.enabled=false",
                "spring.cloud.nacos.discovery.enabled=false",
                "spring.cloud.discovery.enabled=false",
                "spring.cloud.service-registry.auto-registration.enabled=false",
                "spring.main.banner-mode=off",
                "logging.level.root=WARN"
        }
)
class WsVirtualThreadProbeTest {

    /** 与 WebSocketConfig 注册的 9 个端点保持一致。 */
    private static final List<String> WSS_PATHS = List.of(
            "/wss/chat",
            "/wss/private-chat",
            "/wss/group-chat",
            "/wss/anonymous-chat",
            "/wss/lts-chat",
            "/wss/voice-chat",
            "/wss/location-share",
            "/wss/live-stream",
            "/wss/remote-control"
    );

    private static final Map<String, ProbeHandler> HANDLERS = new ConcurrentHashMap<>();

    @LocalServerPort
    private int port;

    @Test
    void allWssEndpointsCallbackThreadShouldBeVirtual() throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();

        // 先确认虚拟线程配置对普通 HTTP 请求生效，作为对照组
        HttpResponse<String> httpResponse = client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/probe/http-thread"))
                        .timeout(Duration.ofSeconds(5))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        System.out.println("\n===== 对照组：普通 HTTP 请求线程 =====");
        System.out.println(httpResponse.body());

        List<String> nonVirtualPaths = new ArrayList<>();

        System.out.println("\n===== 9 个 WSS 端点回调线程 =====");
        for (String path : WSS_PATHS) {
            ProbeHandler handler = HANDLERS.get(path);
            WebSocket ws = client.newWebSocketBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .buildAsync(URI.create("ws://127.0.0.1:" + port + path), new SilentListener())
                    .get(5, TimeUnit.SECONDS);

            ThreadInfo openThread = handler.onOpen.get(5, TimeUnit.SECONDS);
            ws.sendText("ping", true).get(5, TimeUnit.SECONDS);
            ThreadInfo messageThread = handler.onMessage.get(5, TimeUnit.SECONDS);

            System.out.printf("%-24s open: %-42s virtual=%-5s | message: %-42s virtual=%s%n",
                    path,
                    openThread.name(), openThread.virtual(),
                    messageThread.name(), messageThread.virtual());

            if (!openThread.virtual() || !messageThread.virtual()) {
                nonVirtualPaths.add(path);
            }

            ws.sendClose(WebSocket.NORMAL_CLOSURE, "probe done").get(5, TimeUnit.SECONDS);
        }

        System.out.println("\n===== 结论 =====");
        if (nonVirtualPaths.isEmpty()) {
            System.out.println("全部 9 个 WSS 端点：open 与 message 回调均为虚拟线程");
        } else {
            System.out.println("以下 WSS 端点存在非虚拟线程回调: " + nonVirtualPaths);
        }
        System.out.println();

        assertTrue(nonVirtualPaths.isEmpty(),
                "以下 WSS 端点的回调不在虚拟线程上: " + nonVirtualPaths);
    }

    /** 采集到的线程信息 */
    record ThreadInfo(String name, boolean virtual, String group, String topFrame) {
        static ThreadInfo of(Thread thread) {
            StackTraceElement[] stack = thread.getStackTrace();
            String groupName = thread.getThreadGroup() == null ? "-" : thread.getThreadGroup().getName();
            String top = stack.length == 0 ? "-" : stack[0].toString();
            return new ThreadInfo(thread.getName(), thread.isVirtual(), groupName, top);
        }
    }

    /** 只负责接收服务端回包，确保连接不被关闭 */
    private static final class SilentListener implements WebSocket.Listener {
        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            webSocket.request(1);
            return null;
        }
    }

    /** 在回调里记录线程信息的探针 Handler */
    static final class ProbeHandler extends TextWebSocketHandler {
        final CompletableFuture<ThreadInfo> onOpen = new CompletableFuture<>();
        final CompletableFuture<ThreadInfo> onMessage = new CompletableFuture<>();

        @Override
        public void afterConnectionEstablished(WebSocketSession session) {
            onOpen.complete(ThreadInfo.of(Thread.currentThread()));
        }

        @Override
        protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
            onMessage.complete(ThreadInfo.of(Thread.currentThread()));
            session.sendMessage(new TextMessage("pong"));
        }

        @Override
        public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
            // no-op
        }
    }

    @RestController
    static class HttpThreadProbeController {
        @GetMapping("/probe/http-thread")
        Map<String, Object> thread() {
            Thread current = Thread.currentThread();
            return Map.of(
                    "name", current.getName(),
                    "virtual", current.isVirtual(),
                    "group", current.getThreadGroup() == null ? "-" : current.getThreadGroup().getName()
            );
        }
    }

    /** 与生产相同的注册方式，但 handler 换成只记录线程的探针 */
    @Configuration
    @EnableWebSocket
    static class WsProbeConfig implements WebSocketConfigurer {
        @Override
        public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
            for (String path : WSS_PATHS) {
                ProbeHandler handler = new ProbeHandler();
                HANDLERS.put(path, handler);
                registry.addHandler(handler, path).setAllowedOriginPatterns("*");
            }
        }
    }

    /** 最小启动类：不扫描 com.im.pivot 下的真实业务组件 */
    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            DataSourceAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            DataJpaRepositoriesAutoConfiguration.class,
            DataRedisAutoConfiguration.class,
            DataRedisReactiveAutoConfiguration.class,
            DataRedisRepositoriesAutoConfiguration.class,
            RocketMQAutoConfiguration.class,
            NacosConfigAutoConfiguration.class,
            NacosDiscoveryAutoConfiguration.class,
            NacosServiceRegistryAutoConfiguration.class,
            NacosServiceAutoConfiguration.class
    })
    @Import({WsProbeConfig.class, HttpThreadProbeController.class})
    static class ProbeApplication {
    }
}
