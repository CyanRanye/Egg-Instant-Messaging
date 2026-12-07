package com.im.pivot.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.im.pivot.config.RtcProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * SFU 多实例路由
 */
@Slf4j
@Component
public class SfuCluster {

    private final RtcProperties rtcProperties;
    /** 顺序固定（LinkedHashMap 仅用于表达「配置顺序即稳定哈希顺序」） */
    private final Map<String, SfuInternalClient> clients = new LinkedHashMap<>();
    /** roomId -> 实例：保证同一房间始终落在同一 SFU 上 */
    private final ConcurrentHashMap<String, SfuInternalClient> bindings = new ConcurrentHashMap<>();
    private volatile SfuEventConsumer eventConsumer;

    public SfuCluster(RtcProperties rtcProperties,
                      @Value("${im.sfu.url:ws://127.0.0.1:3350}") String url,
                      @Value("${im.sfu.urls:}") String urls,
                      @Value("${im.sfu.token:}") String token) {
        this.rtcProperties = rtcProperties;
        for (String target : parseUrls(url, urls)) {
            SfuInternalClient client = new SfuInternalClient(rtcProperties, target, token);
            client.setConnectionListener(connected -> {
                if (!connected) {
                    // 实例不可用：解除它承载的所有房间，后续信令重新哈希到健康实例
                    bindings.entrySet().removeIf(entry -> entry.getValue() == client);
                }
            });
            clients.put(target, client);
        }
        if (clients.isEmpty()) {
            throw new IllegalStateException("未配置任何 SFU 地址（im.sfu.url / im.sfu.urls）");
        }
        log.info("SFU 实例列表: {}", clients.keySet());
    }

    @PostConstruct
    public void start() {
        SfuEventConsumer consumer = eventConsumer;
        for (SfuInternalClient client : clients.values()) {
            if (consumer != null) client.setEventConsumer(consumer);
            client.start();
        }
    }

    @PreDestroy
    public void stop() {
        for (SfuInternalClient client : clients.values()) {
            try {
                client.stop();
            } catch (Exception e) {
                log.warn("关闭 SFU 通道 {} 失败: {}", client.getUrl(), e.getMessage());
            }
        }
    }

    /** 注册 Node 主动事件：所有实例共用同一个业务路由回调 */
    public void setEventConsumer(SfuEventConsumer consumer) {
        this.eventConsumer = consumer;
        for (SfuInternalClient client : clients.values()) {
            client.setEventConsumer(consumer);
        }
    }

    public CompletableFuture<JsonNode> request(String roomId, String username, String type, Object payload) {
        return request(roomId, username, null, type, payload);
    }

    public CompletableFuture<JsonNode> request(String roomId, String username, String clientId,
                                              String type, Object payload) {
        if (rtcProperties.isTrtc()) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("当前为 TRTC 模式，SFU 内部通道未启用"));
        }
        SfuInternalClient client = instanceFor(roomId);
        if (client == null) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("没有可用的 SFU 实例（全部通道未连接）"));
        }
        return client.request(roomId, username, clientId, type, payload);
    }

    public void leaveRoom(String roomId, String username) {
        leaveRoom(roomId, username, null);
    }

    public void leaveRoom(String roomId, String username, String clientId) {
        if (rtcProperties.isTrtc()) return;
        SfuInternalClient client = instanceFor(roomId);
        if (client == null) {
            log.warn("通知 SFU 释放用户 {} 失败：没有可用实例 (room={})", username, roomId);
            return;
        }
        client.leaveRoom(roomId, username, clientId);
    }

    public void closeRoom(String roomId) {
        if (rtcProperties.isTrtc()) return;
        SfuInternalClient client = instanceFor(roomId);
        if (client == null) {
            log.warn("通知 SFU 关闭房间 {} 失败：没有可用实例", roomId);
            return;
        }
        client.closeRoom(roomId);
    }

    /**
     * 选择实例：优先复用房间绑定；绑定实例掉线后按「可用实例列表的稳定哈希」重新选择。
     * 选择结果写入 bindings，保证同一房间后续信令固定落到同一实例。
     */
    private SfuInternalClient instanceFor(String roomId) {
        SfuInternalClient bound = bindings.get(roomId);
        if (bound != null) {
            if (bound.isConnected()) return bound;
            bindings.remove(roomId, bound);
        }
        List<SfuInternalClient> connected = new ArrayList<>();
        for (SfuInternalClient client : clients.values()) {
            if (client.isConnected()) connected.add(client);
        }
        if (connected.isEmpty()) return null;
        int index = Math.floorMod(String.valueOf(roomId).hashCode(), connected.size());
        SfuInternalClient chosen = connected.get(index);
        SfuInternalClient existing = bindings.putIfAbsent(roomId, chosen);
        // 并发首访时可能已被其他线程绑定到另一个健康实例，以先写入者为准
        return existing != null && existing.isConnected() ? existing : chosen;
    }

    /** 解析地址：urls 优先，未配置时回落到单实例 url；去重并保持配置顺序 */
    private static List<String> parseUrls(String url, String urls) {
        List<String> result = new ArrayList<>();
        String raw = (urls == null || urls.isBlank()) ? url : urls;
        if (raw == null) return result;
        for (String item : raw.split("[,\\s]+")) {
            String value = item.trim();
            if (!value.isEmpty() && !result.contains(value)) {
                result.add(value);
            }
        }
        return result;
    }
}
