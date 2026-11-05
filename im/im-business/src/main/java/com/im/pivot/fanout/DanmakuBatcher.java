package com.im.pivot.fanout;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.model.LiveStreamMessage;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 直播间弹幕合批器：把「每条消息一次扇出」压成「每窗口一次扇出」，并在合批前做房间级采样。
 *
 * <p><b>为什么需要它</b>：一条弹幕的扇出成本是 {@code O(订阅连接数)}，
 * 1 万条/秒 × 5 万观众 = 5 亿次投递/秒，靠调队列参数救不了；只能同时降低
 * 「消息条数」（采样）与「扇出次数」（合批）。</p>
 *
 * <p><b>采样策略</b>：以窗口为单位自适应。上一窗口收到 {@code received} 条、
 * 预算 {@code perWindowBudget} 条，则本窗口保留概率
 * {@code p = min(1, perWindowBudget / received)}。低峰全量、洪峰按比例随机保留，
 * 观众看到的是「随机的一部分」，而不是「每秒最前面的 N 条」——避免快嘴用户长期霸屏。</p>
 *
 * <p><b>统一采样 + 主播豁免</b>：采样只看「本窗口到达量是否超出预算」，
 * 不区分刷屏与正常互动。唯一例外是主播消息（{@code priority}）——
 * 主播发言价值高，必须送达，但仍受 {@code maxBufferedPerWindow} 硬上限保护。</p>
 *
 * <p><b>自己发的弹幕必见</b>不经由此处的「必达」实现：发送者由前端乐观渲染，
 * 服务端只回 {@code chat_ack}（见 {@code LiveStreamHandler#handleChatMessage}），
 * 因此被采样掉也不会影响发送者自己的观感。</p>
 *
 * <p><b>内存边界</b>：每房间一个队列，容量硬上限 {@code maxBufferedPerWindow}，
 * 单帧条数上限 {@code maxPerFrame}；房间空闲超过 60s 自动摘除，避免房间号累积。</p>
 */
@Slf4j
@Component
public class DanmakuBatcher {

    /** 合批结果的去向：由 LiveStreamHandler 接到本地扇出 + 跨节点广播 */
    public interface FrameSink {
        void accept(String roomId, String frameJson);
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final long IDLE_EVICT_MS = 60_000L;

    private final int flushIntervalMs;
    private final int maxMsgPerSec;
    private final int maxPerFrame;
    private final int maxBufferedPerWindow;
    /** 每窗口预算：maxMsgPerSec × flushIntervalMs / 1000，向下取整但至少 1 */
    private final int perWindowBudget;
    /** 帧类型：danmaku_batch（飘屏采样）/ chat_batch（直播间消息，高保留率） */
    private final String frameType;

    private final ConcurrentHashMap<String, RoomBuffer> rooms = new ConcurrentHashMap<>();
    private final ScheduledExecutorService flusher;
    private volatile FrameSink frameSink = (roomId, json) -> { };

    private final AtomicLong frames = new AtomicLong();
    private final AtomicLong itemsDelivered = new AtomicLong();
    private final AtomicLong sampledOut = new AtomicLong();
    private final AtomicLong roomEvicted = new AtomicLong();

    @Autowired
    public DanmakuBatcher(
            @Value("${live.danmaku.flush-interval-ms:50}") int flushIntervalMs,
            @Value("${live.danmaku.max-msg-per-sec:300}") int maxMsgPerSec,
            @Value("${live.danmaku.max-per-frame:20}") int maxPerFrame,
            @Value("${live.danmaku.max-buffered-per-window:256}") int maxBufferedPerWindow) {
        this(flushIntervalMs, maxMsgPerSec, maxPerFrame, maxBufferedPerWindow, "danmaku_batch");
    }

    /**
     * @param frameType 帧的 {@code type} 字段。弹幕通道用 {@code danmaku_batch}，
     *                  直播间消息通道用 {@code chat_batch} —— 前端据此决定进飘屏层还是聊天列表。
     */
    public DanmakuBatcher(int flushIntervalMs, int maxMsgPerSec, int maxPerFrame,
                          int maxBufferedPerWindow, String frameType) {
        this.flushIntervalMs = Math.max(10, flushIntervalMs);
        this.maxMsgPerSec = Math.max(1, maxMsgPerSec);
        this.maxPerFrame = Math.max(1, maxPerFrame);
        this.maxBufferedPerWindow = Math.max(this.maxPerFrame, maxBufferedPerWindow);
        this.perWindowBudget = Math.max(1, (int) ((long) this.maxMsgPerSec * this.flushIntervalMs / 1000L));
        this.frameType = frameType != null ? frameType : "danmaku_batch";

        this.flusher = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "live-batcher-" + this.frameType);
            t.setDaemon(true);
            return t;
        });
    }

    @PostConstruct
    public void start() {
        flusher.scheduleWithFixedDelay(this::flushAll,
                flushIntervalMs, flushIntervalMs, TimeUnit.MILLISECONDS);
        log.info("弹幕合批器启动: interval={}ms, budget={}条/窗口, maxPerFrame={}, maxBuffered={}",
                flushIntervalMs, perWindowBudget, maxPerFrame, maxBufferedPerWindow);
    }

    @PreDestroy
    public void stop() {
        flusher.shutdownNow();
        rooms.clear();
    }

    public void setFrameSink(FrameSink sink) {
        if (sink != null) {
            this.frameSink = sink;
        }
    }

    /**
     * 提交一条弹幕。
     *
     * @param priority 主播消息：绕过采样（仍受缓冲硬上限约束），并在单帧裁剪时优先保留
     * @return 消息 seq（&gt;0 表示本窗口会发给其他人）；0 表示被采样丢弃
     */
    public long offer(String roomId, LiveStreamMessage message, boolean priority) {
        if (roomId == null || message == null) {
            return 0L;
        }
        RoomBuffer buffer = bufferOf(roomId);
        if (buffer == null) {
            return 0L;
        }
        long seq = buffer.seq.incrementAndGet();
        message.setSeq(seq);
        buffer.received.incrementAndGet();

        // 硬上限优先于采样：内存比「多发一条弹幕」重要。
        // 用独立计数器而不是 queue.size()：ConcurrentLinkedQueue.size() 是 O(n) 遍历，
        // 洪峰下每条弹幕都调一次会把 CPU 全烧在这里。
        if (buffer.size.incrementAndGet() > maxBufferedPerWindow) {
            buffer.size.decrementAndGet();
            sampledOut.incrementAndGet();
            return 0L;
        }
        // 统一采样：只看「本窗口到达量是否超过预算」，不区分刷屏还是正常互动。
        // 唯一豁免是主播消息（priority）—— 主播发言价值高，必须送达，
        // 但仍受 maxBufferedPerWindow 硬上限保护，避免极端情况下内存失控。
        if (!priority && ThreadLocalRandom.current().nextDouble() >= buffer.keepProbability) {
            buffer.size.decrementAndGet();
            sampledOut.incrementAndGet();
            return 0L;
        }
        buffer.queue.offer(new Pending(message, seq, priority));
        buffer.lastActive = System.currentTimeMillis();
        return seq;
    }

    /** 房间结束/迁移时清理，避免队列与房间号长期驻留 */
    public void removeRoom(String roomId) {
        RoomBuffer buffer = rooms.remove(roomId);
        if (buffer != null) {
            buffer.closed = true;
            buffer.queue.clear();
            buffer.size.set(0);
        }
    }

    /** 监控指标，随 /api/admin/monitor/fanout 一起暴露 */
    public Map<String, Object> stats() {
        Map<String, Object> result = new LinkedHashMap<>();
        long buffered = 0;
        for (RoomBuffer buffer : rooms.values()) {
            buffered += buffer.size.get();
        }
        result.put("rooms", rooms.size());
        result.put("frameType", frameType);
        result.put("frames", frames.get());
        result.put("frameItems", itemsDelivered.get());
        result.put("sampledOut", sampledOut.get());
        result.put("buffered", buffered);
        result.put("roomsEvicted", roomEvicted.get());
        result.put("flushIntervalMs", flushIntervalMs);
        result.put("perWindowBudget", perWindowBudget);
        result.put("maxPerFrame", maxPerFrame);
        return result;
    }

    // ==================== 内部实现 ====================

    /**
     * 取房间缓冲。空闲房间被摘除的瞬间可能拿到已关闭的缓冲，
     * 这里重试一次重新创建，避免消息静默丢失。
     */
    private RoomBuffer bufferOf(String roomId) {
        for (int i = 0; i < 2; i++) {
            RoomBuffer buffer = rooms.computeIfAbsent(roomId, k -> new RoomBuffer());
            if (!buffer.closed) {
                return buffer;
            }
        }
        return null;
    }

    /** 扇出一个窗口（package-private：单元测试直接驱动，不依赖定时器） */
    void flushAll() {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, RoomBuffer> entry : rooms.entrySet()) {
            String roomId = entry.getKey();
            RoomBuffer buffer = entry.getValue();
            try {
                flushRoom(roomId, buffer);
            } catch (Exception e) {
                // 单房间异常不影响其他房间，下一窗口继续
                log.warn("弹幕合批异常: room={}, error={}", roomId, e.getMessage());
            }
            if (buffer.size.get() == 0 && now - buffer.lastActive > IDLE_EVICT_MS) {
                buffer.closed = true;
                if (rooms.remove(roomId, buffer)) {
                    roomEvicted.incrementAndGet();
                }
            }
        }
    }

    private void flushRoom(String roomId, RoomBuffer buffer) {
        // 用上一窗口的到达量估算本窗口保留概率，实现自适应采样
        long received = buffer.received.getAndSet(0);
        buffer.keepProbability = received <= perWindowBudget
                ? 1.0d
                : Math.max(0.02d, (double) perWindowBudget / (double) received);

        List<Pending> all = new ArrayList<>();
        Pending pending;
        while ((pending = buffer.queue.poll()) != null) {
            buffer.size.decrementAndGet();
            all.add(pending);
            if (all.size() >= maxBufferedPerWindow) {
                break;
            }
        }
        if (all.isEmpty()) {
            return;
        }

        List<Pending> selected = select(all);
        List<LiveStreamMessage> items = new ArrayList<>(selected.size());
        for (Pending item : selected) {
            items.add(item.message());
        }
        if (items.isEmpty()) {
            return;
        }

        long frameSeq = buffer.frameSeq.incrementAndGet();
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("type", frameType);
        frame.put("roomId", roomId);
        frame.put("seq", frameSeq);
        frame.put("items", items);

        try {
            frameSink.accept(roomId, MAPPER.writeValueAsString(frame));
        } catch (Exception e) {
            log.warn("弹幕帧序列化失败: room={}, error={}", roomId, e.getMessage());
            return;
        }
        frames.incrementAndGet();
        itemsDelivered.addAndGet(items.size());
        if (all.size() > selected.size()) {
            sampledOut.addAndGet(all.size() - selected.size());
        }
        buffer.lastActive = System.currentTimeMillis();
    }

    /**
     * 单帧条数裁剪：优先保留主播消息，其余按 seq 升序（时间序）。
     * 正常情况下窗口预算 ≤ maxPerFrame，这段只是兜底。
     */
    private List<Pending> select(List<Pending> all) {
        if (all.size() <= maxPerFrame) {
            all.sort(Comparator.comparingLong(Pending::seq));
            return all;
        }
        List<Pending> priorities = new ArrayList<>();
        List<Pending> normals = new ArrayList<>();
        for (Pending pending : all) {
            (pending.priority() ? priorities : normals).add(pending);
        }
        priorities.sort(Comparator.comparingLong(Pending::seq));
        if (priorities.size() >= maxPerFrame) {
            return new ArrayList<>(priorities.subList(0, maxPerFrame));
        }
        normals.sort(Comparator.comparingLong(Pending::seq));
        int normalQuota = maxPerFrame - priorities.size();
        if (normals.size() > normalQuota) {
            normals = new ArrayList<>(normals.subList(0, normalQuota));
        }
        List<Pending> merged = new ArrayList<>(priorities);
        merged.addAll(normals);
        merged.sort(Comparator.comparingLong(Pending::seq));
        return merged;
    }

    private record Pending(LiveStreamMessage message, long seq, boolean priority) {
    }

    private static final class RoomBuffer {
        private final Queue<Pending> queue = new ConcurrentLinkedQueue<>();
        /** 队列元素计数：ConcurrentLinkedQueue.size() 是 O(n)，洪峰下不能每条都调 */
        private final AtomicInteger size = new AtomicInteger();
        private final AtomicLong seq = new AtomicLong();
        private final AtomicLong frameSeq = new AtomicLong();
        private final AtomicLong received = new AtomicLong();
        /** 本窗口保留概率，由上一窗口的到达量推导，初始全量保留 */
        private volatile double keepProbability = 1.0d;
        private volatile long lastActive = System.currentTimeMillis();
        private volatile boolean closed = false;
    }
}
