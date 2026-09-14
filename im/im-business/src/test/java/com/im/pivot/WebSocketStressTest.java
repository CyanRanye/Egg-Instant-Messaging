package com.im.pivot;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.security.KeyManagementException;
import java.security.NoSuchAlgorithmException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import org.junit.jupiter.api.Test;

/**
 * WebSocket 连接压测工具类
 * 使用虚拟线程 (Virtual Threads) 进行 WebSocket 连接压测，
 * 实时监控系统资源（CPU、内存）和连接数。
 * 连接路径: 压测客户端 → im-gateway(网关) → im-business，带 JWT 认证。
 * token 由压测人员手动提供（-Dstress.token=xxx 或交互式输入），拼接到握手 URL 的 token 参数；
 * 网关与业务层均会校验该 token，因此所有压测连接共享同一用户身份（压测目标为连接数）。
 *   1. 确认下方 DEFAULT_BUSINESS 为你的网关地址（HTTPS/WSS）
 *   2. 准备一个有效 JWT：登录平台后从 localStorage 的 accessToken 复制
 *   3. 在 IDE Run Configuration 中填入:
 *      VM options: -Dstress.token=<JWT>
 *      Program arguments: <端点编号> <每秒连接数> [网关地址]
 *      示例: 1 10 https://localhost:8443
 *      端点编号: 1-8 对应具体通道，9 表示全部通道
 */
public class WebSocketStressTest {

    static {
        System.setProperty("jdk.internal.httpclient.disableHostnameVerification", "true");
    }

    // ============================================================
    // 默认目标地址：im-gateway（HTTPS/WSS），改成你的网关实际地址
    // ============================================================
    private static final String DEFAULT_BUSINESS = "https://localhost:8443";

    // ============================================================
    // 压测 JWT：可在此硬编码（登录平台后从 localStorage 复制 accessToken），
    // 也可用 -Dstress.token=<JWT> 覆盖；两者都为空时启动报错
    // ============================================================
    private static final String DEFAULT_TOKEN = "";

    // ============================================================
    // 失败策略：累计失败达到阈值才终止压测（默认 20 次，可用 -Dstress.maxFailures=N 覆盖）
    // 可选 -Dstress.maxSeconds=N 限制最长运行秒数（0=不限），到时正常结束
    // ============================================================
    private static final int MAX_FAILURES = Integer.getInteger("stress.maxFailures", 20);
    private static final long MAX_RUN_SECONDS = Long.getLong("stress.maxSeconds", 0);

    private static final List<EndpointInfo> ENDPOINTS = List.of(
            new EndpointInfo("/wss/chat", "世界大厅"),
            new EndpointInfo("/wss/private-chat", "私聊"),
            new EndpointInfo("/wss/group-chat", "群聊"),
            new EndpointInfo("/wss/anonymous-chat", "聊天匹配"),
            new EndpointInfo("/wss/lts-chat", "聊天室"),
            new EndpointInfo("/wss/voice-chat", "语音通话"),
            new EndpointInfo("/wss/live-stream", "直播流"),
            new EndpointInfo("/wss/remote-control", "远程控屏")
    );

    private static final HttpClient HTTP_CLIENT = createTrustAllHttpClient();

    private static HttpClient createTrustAllHttpClient() {
        try {
            TrustManager[] trustAll = new TrustManager[] {
                    new X509TrustManager() {
                        public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                        public void checkClientTrusted(X509Certificate[] certs, String authType) { }
                        public void checkServerTrusted(X509Certificate[] certs, String authType) { }
                    }
            };
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, trustAll, new java.security.SecureRandom());
            SSLParameters params = sslContext.getDefaultSSLParameters();
            params.setEndpointIdentificationAlgorithm("");
            return HttpClient.newBuilder()
                    .sslContext(sslContext)
                    .sslParameters(params)
                    .build();
        } catch (KeyManagementException | NoSuchAlgorithmException e) {
            throw new RuntimeException("无法创建 SSLContext", e);
        }
    }

    private final AtomicInteger activeConnections = new AtomicInteger(0);
    private final AtomicInteger successCount = new AtomicInteger(0);
    private final AtomicInteger failCount = new AtomicInteger(0);
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final List<WebSocket> connections = Collections.synchronizedList(new ArrayList<>());

    private final OperatingSystemMXBean osBean =
            ManagementFactory.getPlatformMXBean(com.sun.management.OperatingSystemMXBean.class);

    private String gatewayUrl;
    private String wsBaseUrl;
    private String token;
    private int connectionsPerSecond;
    private List<EndpointInfo> selectedEndpoints;

    private volatile long startTime;

    public static void main(String[] args) {
        if (args.length >= 2) {
            new WebSocketStressTest().startWithArgs(args);
        } else {
            new WebSocketStressTest().startInteractive();
        }
    }

    @Test
    public void runStressTestWithDefaults() {
        System.out.println("=== 通过 JUnit @Test 运行压测，使用默认配置 ===");
        runWithDefaults();
    }

    public void runWithDefaults() {
        gatewayUrl = DEFAULT_BUSINESS;
        wsBaseUrl = deriveWsUrl(gatewayUrl);
        selectedEndpoints = new ArrayList<>(ENDPOINTS);
        connectionsPerSecond = 10;

        token = resolveToken();
        if (token.isEmpty()) {
            System.err.println("错误: 未提供 JWT token，请在 DEFAULT_TOKEN 硬编码或使用 -Dstress.token=<JWT>");
            return;
        }

        printConfigSummary();
        startMonitoring();
        runStressTest();
    }

    private void startWithArgs(String[] args) {
        try {
            int endpointChoice = Integer.parseInt(args[0]);
            int cps = Integer.parseInt(args[1]);

            gatewayUrl = args.length >= 3 ? args[2] : DEFAULT_BUSINESS;
            wsBaseUrl = deriveWsUrl(gatewayUrl);

            if (endpointChoice == ENDPOINTS.size() + 1) {
                selectedEndpoints = new ArrayList<>(ENDPOINTS);
            } else if (endpointChoice >= 1 && endpointChoice <= ENDPOINTS.size()) {
                selectedEndpoints = List.of(ENDPOINTS.get(endpointChoice - 1));
            } else {
                System.err.println("错误: 端点编号必须在 1-" + (ENDPOINTS.size() + 1) + " 之间");
                System.err.println("  1-" + ENDPOINTS.size() + " 对应具体通道，" + (ENDPOINTS.size() + 1) + " 表示全部通道");
                System.exit(1);
                return;
            }

            if (cps <= 0) {
                System.err.println("错误: 每秒连接数必须大于 0");
                System.exit(1);
                return;
            }
            connectionsPerSecond = cps;

            token = resolveToken();
            if (token.isEmpty()) {
                System.err.println("错误: 未提供 JWT token，请在 DEFAULT_TOKEN 硬编码或使用 -Dstress.token=<JWT>");
                System.exit(1);
                return;
            }

            printBanner();
            System.out.println("运行模式: 命令行参数（非交互式）");
            System.out.println("连接模式: 走网关（手动 JWT 认证）");
            System.out.println("目标地址: " + gatewayUrl + " → WebSocket: " + wsBaseUrl);
            System.out.println();

            printConfigSummary();
            startMonitoring();
            runStressTest();

        } catch (NumberFormatException e) {
            System.err.println("错误: 参数格式不正确");
            System.err.println("用法: java -Dstress.token=<JWT> WebSocketStressTest <端点编号> <每秒连接数> [网关地址]");
            System.err.println("示例: java -Dstress.token=<JWT> WebSocketStressTest 1 10 https://localhost:8443");
            System.exit(1);
        }
    }

    private void startInteractive() {
        try (Scanner scanner = new Scanner(System.in)) {
            printBanner();

            System.out.println("走网关压测：需要提供有效 JWT（-Dstress.token 或交互输入）。");
            System.out.printf("请输入网关地址 [默认: %s]: ", DEFAULT_BUSINESS);
            String gatewayInput = scanner.nextLine().trim();
            gatewayUrl = gatewayInput.isEmpty() ? DEFAULT_BUSINESS : gatewayInput;
            wsBaseUrl = deriveWsUrl(gatewayUrl);

            token = resolveToken();
            if (token.isEmpty()) {
                System.out.println("请输入 JWT token（从平台登录态 localStorage 复制）: ");
                token = scanner.nextLine().trim();
            } else {
                System.out.println("已使用硬编码/系统属性 JWT token（DEFAULT_TOKEN 或 -Dstress.token）");
            }
            if (token.isEmpty()) {
                System.err.println("错误: 未提供 JWT token，无法启动压测");
                return;
            }

            System.out.println("目标: " + gatewayUrl + " → WebSocket: " + wsBaseUrl);
            System.out.println();

            selectEndpoint(scanner);
            connectionsPerSecond = readConnectionsPerSecond(scanner);

            printConfigSummary();

            System.out.print("按 Enter 键开始压测...");
            System.in.read();

            startMonitoring();
            runStressTest();

        } catch (Exception e) {
            System.err.println("\n启动失败: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private void printBanner() {
        System.out.println("╔══════════════════════════════════════════════════╗");
        System.out.println("║       WebSocket 连接压测工具 (Virtual Threads)      ║");
        System.out.println("╚══════════════════════════════════════════════════╝");
        System.out.println();
    }

    /**
     * 解析压测 JWT：-Dstress.token 系统属性优先，其次硬编码 DEFAULT_TOKEN
     */
    private String resolveToken() {
        String t = System.getProperty("stress.token", "");
        return t.isEmpty() ? DEFAULT_TOKEN : t;
    }

    private String deriveWsUrl(String gateway) {
        String normalized = gateway.startsWith("http") ? gateway : "https://" + gateway;
        if (normalized.startsWith("https://")) {
            return normalized.replace("https://", "wss://");
        } else {
            return normalized.replace("http://", "ws://");
        }
    }

    private void selectEndpoint(Scanner scanner) {
        System.out.println("请选择要压测的 WebSocket 通道:");
        System.out.println("──────────────────────────────────────────────────");
        for (int i = 0; i < ENDPOINTS.size(); i++) {
            System.out.printf("  %2d. %-25s (%s)%n", i + 1, ENDPOINTS.get(i).path, ENDPOINTS.get(i).description);
        }
        System.out.printf("  %2d. 全部通道同时压测%n", ENDPOINTS.size() + 1);
        System.out.println("──────────────────────────────────────────────────");

        while (true) {
            System.out.print("请输入选项编号: ");
            String input = scanner.nextLine().trim();
            try {
                int choice = Integer.parseInt(input);
                if (choice == ENDPOINTS.size() + 1) {
                    selectedEndpoints = new ArrayList<>(ENDPOINTS);
                    System.out.println("已选择: 全部通道");
                    return;
                } else if (choice >= 1 && choice <= ENDPOINTS.size()) {
                    selectedEndpoints = List.of(ENDPOINTS.get(choice - 1));
                    System.out.println("已选择: " + ENDPOINTS.get(choice - 1).path);
                    return;
                }
            } catch (NumberFormatException ignored) {
            }
            System.out.println("无效选项，请重新输入。");
        }
    }

    private int readConnectionsPerSecond(Scanner scanner) {
        while (true) {
            System.out.print("请输入每秒新增连接数 (建议 1-1000): ");
            String input = scanner.nextLine().trim();
            try {
                int cps = Integer.parseInt(input);
                if (cps > 0) {
                    return cps;
                }
            } catch (NumberFormatException ignored) {
            }
            System.out.println("请输入一个大于 0 的整数。");
        }
    }

    private void printConfigSummary() {
        System.out.println("\n╔══════════════════════════════════════════════════╗");
        System.out.println("║                 压测配置摘要                       ║");
        System.out.println("╠══════════════════════════════════════════════════╣");
        System.out.printf("  %-20s: %s (走网关)%n", "目标地址", gatewayUrl);
        System.out.printf("  %-20s: %s%n", "认证方式", "手动 JWT（token 参数）");
        System.out.println("  连接路径: 压测客户端 → im-gateway → im-business");
        String maskedToken = token.length() > 20 ? token.substring(0, 20) + "..." : token;
        System.out.printf("  %-20s: %s%n", "JWT token", maskedToken);
        System.out.println("  压测通道:");
        for (EndpointInfo ep : selectedEndpoints) {
            System.out.printf("    - %s (%s)%n", ep.path, ep.description);
        }
        System.out.printf("  %-20s: %d 条/秒%n", "每秒新增连接数", connectionsPerSecond);
        System.out.println("╚══════════════════════════════════════════════════╝");
        System.out.println();
    }

    private void startMonitoring() {
        startTime = System.currentTimeMillis();
        Thread.ofVirtual().name("monitor").start(() -> {
            while (running.get()) {
                printRealtimeStats();
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        });
    }

    private void printRealtimeStats() {
        double cpuLoad = ((com.sun.management.OperatingSystemMXBean) osBean).getCpuLoad();
        double cpuPercent = cpuLoad < 0 ? 0.0 : cpuLoad * 100;

        long totalMemory = Runtime.getRuntime().totalMemory();
        long freeMemory = Runtime.getRuntime().freeMemory();
        long usedMemory = totalMemory - freeMemory;
        double memoryPercent = (double) usedMemory / totalMemory * 100;

        long elapsed = (System.currentTimeMillis() - startTime) / 1000;
        int active = activeConnections.get();
        int success = successCount.get();
        int fail = failCount.get();

        System.out.printf(
                "\r[%4ds] 活跃连接: %6d | 成功: %6d | 失败: %6d | CPU: %5.1f%% | 内存: %5.1f%% (%dMB/%dMB)",
                elapsed, active, success, fail,
                cpuPercent, memoryPercent,
                usedMemory / (1024 * 1024),
                totalMemory / (1024 * 1024)
        );
    }

    private void runStressTest() {
        int endpointIndex = 0;
        long intervalNanos = (long) (1_000_000_000.0 / connectionsPerSecond);
        long nextScheduleTime = System.nanoTime();

        try {
            while (running.get() && (MAX_RUN_SECONDS <= 0
                    || (System.currentTimeMillis() - startTime) / 1000 < MAX_RUN_SECONDS)) {
                EndpointInfo endpoint = selectedEndpoints.get(endpointIndex % selectedEndpoints.size());
                endpointIndex++;

                String ep = endpoint.path;
                Thread.ofVirtual().name("ws-" + ep.substring(5) + "-" + endpointIndex).start(() -> {
                    WebSocket ws = null;
                    try {
                        ws = connectWebSocket(ep);
                        connections.add(ws);
                        activeConnections.incrementAndGet();
                        successCount.incrementAndGet();
                    } catch (Exception e) {
                        Throwable cause = e instanceof java.util.concurrent.ExecutionException 
                                ? e.getCause() : e;
                        System.err.println("连接失败 [" + ep + "]: " + cause);
                        if (cause instanceof java.net.http.WebSocketHandshakeException handshakeEx) {
                            System.err.println("  握手失败 - HTTP状态码: " 
                                    + handshakeEx.getResponse().statusCode());
                        }
                        failCount.incrementAndGet();
                        if (ws != null) {
                            connections.remove(ws);
                        }
                        System.err.println("  累计失败: " + failCount.get() + "/" + MAX_FAILURES);
                        if (failCount.get() >= MAX_FAILURES) {
                            stopWithError("连接失败达到阈值 [" + ep + "]: "
                                    + cause.getClass().getSimpleName() + ": " + cause.getMessage());
                        }
                    }
                });

                nextScheduleTime += intervalNanos;
                long sleepNanos = nextScheduleTime - System.nanoTime();
                if (sleepNanos > 0) {
                    long sleepMillis = sleepNanos / 1_000_000;
                    int sleepNanosRemainder = (int) (sleepNanos % 1_000_000);
                    Thread.sleep(sleepMillis, sleepNanosRemainder);
                } else {
                    nextScheduleTime = System.nanoTime();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            stopWithError("压测被中断: " + e.getMessage());
        }
        if (running.get()) {
            // 达到设定的运行时长，正常结束
            stopNormal("达到设定的压测时长 (" + MAX_RUN_SECONDS + "s)，正常结束");
        }
    }

    private WebSocket connectWebSocket(String endpoint) throws Exception {
        URI uri = URI.create(wsBaseUrl + endpoint + "?token=" + token);
        WebSocket.Builder builder = HTTP_CLIENT.newWebSocketBuilder();

        CompletableFuture<WebSocket> future = builder
                .buildAsync(uri, new WebSocket.Listener() {
                    @Override
                    public void onOpen(WebSocket webSocket) {
                        webSocket.request(1);
                    }

                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        webSocket.request(1);
                        return null;
                    }

                    @Override
                    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                        activeConnections.decrementAndGet();
                        connections.remove(webSocket);
                        return null;
                    }

                    @Override
                    public void onError(WebSocket webSocket, Throwable error) {
                        activeConnections.decrementAndGet();
                        connections.remove(webSocket);
                    }
                });

        return future.get(10, TimeUnit.SECONDS);
    }

    private void stopWithError(String errorMessage) {
        if (running.compareAndSet(true, false)) {
            printFinalReport(errorMessage);
            cleanup();
            System.exit(1);
        }
    }

    private void stopNormal(String message) {
        if (running.compareAndSet(true, false)) {
            printFinalReport(message);
            cleanup();
            System.exit(0);
        }
    }

    private void printFinalReport(String message) {
        int active = activeConnections.get();
        int success = successCount.get();
        int fail = failCount.get();

        double cpuLoad = ((com.sun.management.OperatingSystemMXBean) osBean).getCpuLoad();
        double cpuPercent = cpuLoad < 0 ? 0.0 : cpuLoad * 100;

        long totalMemory = Runtime.getRuntime().totalMemory();
        long freeMemory = Runtime.getRuntime().freeMemory();
        long usedMemory = totalMemory - freeMemory;

        long elapsed = (System.currentTimeMillis() - startTime) / 1000;

        System.out.println("\n");
        System.out.println("╔══════════════════════════════════════════════════╗");
        System.out.println("║               压测结束 - 最终报告                 ║");
        System.out.println("╠══════════════════════════════════════════════════╣");
        System.out.printf("  运行时长:     %d 秒%n", elapsed);
        System.out.printf("  活跃连接数:   %d 条%n", active);
        System.out.printf("  成功连接数:   %d 条%n", success);
        System.out.printf("  失败连接数:   %d 条%n", fail);
        System.out.printf("  CPU 使用率:   %.1f%%%n", cpuPercent);
        System.out.printf("  内存使用率:   %.1f%% (%dMB/%dMB)%n",
                (double) usedMemory / totalMemory * 100,
                usedMemory / (1024 * 1024),
                totalMemory / (1024 * 1024));
        System.out.println("╠══════════════════════════════════════════════════╣");
        System.out.printf("  结束原因:     %s%n", message);
        System.out.println("╚══════════════════════════════════════════════════╝");
    }

    private void cleanup() {
        for (WebSocket ws : new ArrayList<>(connections)) {
            try {
                ws.sendClose(WebSocket.NORMAL_CLOSURE, "stress test end");
            } catch (Exception ignored) {
            }
        }
        connections.clear();
    }

    private record EndpointInfo(String path, String description) {
    }
}