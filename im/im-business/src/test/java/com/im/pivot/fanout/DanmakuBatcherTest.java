package com.im.pivot.fanout;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.model.LiveStreamMessage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 弹幕合批器测试：只验证确定性行为（合帧、单帧上限、优先级、房间清理），
 * 采样率本身是概率性的，不在单元测试里做比例断言。
 */
class DanmakuBatcherTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static LiveStreamMessage message(String username, String text, boolean host) {
        LiveStreamMessage msg = new LiveStreamMessage();
        msg.setType("chat_message");
        msg.setUsername(username);
        msg.setMessage(text);
        msg.setIsHost(host);
        return msg;
    }

    private List<JsonNode> framesOf(List<String> raw) {
        List<JsonNode> frames = new ArrayList<>();
        for (String json : raw) {
            try {
                frames.add(MAPPER.readTree(json));
            } catch (Exception e) {
                throw new AssertionError("帧不是合法 JSON: " + json, e);
            }
        }
        return frames;
    }

    @Test
    void 同一窗口内的多条弹幕合并成一帧() throws Exception {
        List<String> frames = new CopyOnWriteArrayList<>();
        DanmakuBatcher batcher = new DanmakuBatcher(50, 300, 20, 256);
        batcher.setFrameSink((roomId, json) -> frames.add(json));

        for (int i = 0; i < 5; i++) {
            long seq = batcher.offer("room-1", message("u" + i, "hello" + i, false), false);
            assertTrue(seq > 0, "低峰期不应丢弃弹幕");
        }
        batcher.flushAll();
        batcher.awaitIdle();

        assertEquals(1, frames.size(), "5 条弹幕应合并为 1 帧");
        JsonNode frame = framesOf(frames).get(0);
        assertEquals("danmaku_batch", frame.get("type").asText());
        assertEquals("room-1", frame.get("roomId").asText());
        assertEquals(5, frame.get("items").size());
        // 帧内仍按发送顺序排列
        assertEquals("hello0", frame.get("items").get(0).get("message").asText());
        assertEquals("hello4", frame.get("items").get(4).get("message").asText());
    }

    @Test
    void 单帧条数不超过上限且计数可见() throws Exception {
        List<String> frames = new CopyOnWriteArrayList<>();
        // maxPerFrame = 2：窗口内再多也只发 2 条，避免单帧撑爆前端与带宽
        DanmakuBatcher batcher = new DanmakuBatcher(50, 300, 2, 256);
        batcher.setFrameSink((roomId, json) -> frames.add(json));

        for (int i = 0; i < 10; i++) {
            batcher.offer("room-2", message("u" + i, "m" + i, false), false);
        }
        batcher.flushAll();
        batcher.awaitIdle();

        assertEquals(1, frames.size());
        assertEquals(2, framesOf(frames).get(0).get("items").size());
        assertTrue(((Number) batcher.stats().get("sampledOut")).longValue() > 0,
                "被裁掉的弹幕应计入 sampledOut");
    }

    @Test
    void 主播消息在裁剪时优先保留() throws Exception {
        List<String> frames = new CopyOnWriteArrayList<>();
        DanmakuBatcher batcher = new DanmakuBatcher(50, 300, 2, 256);
        batcher.setFrameSink((roomId, json) -> frames.add(json));

        for (int i = 0; i < 5; i++) {
            batcher.offer("room-3", message("viewer" + i, "normal" + i, false), false);
        }
        batcher.offer("room-3", message("host", "important", true), true);
        batcher.flushAll();
        batcher.awaitIdle();

        JsonNode items = framesOf(frames).get(0).get("items");
        assertEquals(2, items.size());
        boolean hostKept = false;
        for (JsonNode item : items) {
            if ("important".equals(item.get("message").asText())) {
                hostKept = true;
            }
        }
        assertTrue(hostKept, "主播消息应绕过裁剪被保留");
    }

    @Test
    void 超过阈值后普通消息按比例采样() throws Exception {
        List<String> frames = new CopyOnWriteArrayList<>();
        // 20 条/秒 + 50ms 窗口 => 每窗口预算 1 条
        DanmakuBatcher batcher = new DanmakuBatcher(50, 20, 20, 4096);
        batcher.setFrameSink((roomId, json) -> frames.add(json));

        // 第一窗口灌满，让保留概率按 1/2000 收敛（下限 2%）
        for (int i = 0; i < 2000; i++) {
            batcher.offer("room-flood", message("u" + i, "flood" + i, false), false);
        }
        batcher.flushAll();
        batcher.awaitIdle();
        frames.clear();

        // 第二窗口同样 2000 条：不区分刷屏还是正常互动，只看是否超过阈值
        for (int i = 0; i < 2000; i++) {
            batcher.offer("room-flood", message("u" + i, "flood" + i, false), false);
        }
        batcher.flushAll();
        batcher.awaitIdle();

        assertTrue(frames.size() <= 1, "单窗口最多一帧");
        if (!frames.isEmpty()) {
            int kept = framesOf(frames).get(0).get("items").size();
            assertTrue(kept <= 20, "超过阈值后只应保留预算量级，实际保留 " + kept);
        }
        assertTrue(((Number) batcher.stats().get("sampledOut")).longValue() > 0,
                "被采样掉的消息应计入 sampledOut");
    }

    @Test
    void 主播消息在采样阶段不被丢弃() throws Exception {
        List<String> frames = new CopyOnWriteArrayList<>();
        DanmakuBatcher batcher = new DanmakuBatcher(50, 20, 20, 4096);
        batcher.setFrameSink((roomId, json) -> frames.add(json));

        for (int i = 0; i < 2000; i++) {
            batcher.offer("room-host", message("u" + i, "flood" + i, false), false);
        }
        batcher.flushAll();
        batcher.awaitIdle();
        frames.clear();

        // 保留概率已收敛到 2%，此时主播发言必须仍然进帧
        for (int i = 0; i < 2000; i++) {
            batcher.offer("room-host", message("u" + i, "flood" + i, false), false);
        }
        long seq = batcher.offer("room-host", message("host", "important", true), true);
        assertTrue(seq > 0, "主播消息不应被采样丢弃");
        batcher.flushAll();
        batcher.awaitIdle();

        boolean hostKept = false;
        for (String raw : frames) {
            for (JsonNode item : MAPPER.readTree(raw).get("items")) {
                if ("important".equals(item.get("message").asText())) {
                    hostKept = true;
                }
            }
        }
        assertTrue(hostKept, "主播消息必须绕过采样并出现在帧里");
    }

    @Test
    void 房间结束时缓冲清空不再产出帧() {
        List<String> frames = new CopyOnWriteArrayList<>();
        DanmakuBatcher batcher = new DanmakuBatcher(50, 300, 20, 256);
        batcher.setFrameSink((roomId, json) -> frames.add(json));

        batcher.offer("room-4", message("u", "bye", false), false);
        batcher.removeRoom("room-4");
        batcher.flushAll();
        batcher.awaitIdle();

        assertEquals(0, frames.size(), "房间关闭后不应再收到该房间的帧");
    }

    @Test
    void 空房间不产生空帧() {
        List<String> frames = new CopyOnWriteArrayList<>();
        DanmakuBatcher batcher = new DanmakuBatcher(50, 300, 20, 256);
        batcher.setFrameSink((roomId, json) -> frames.add(json));

        batcher.flushAll();
        batcher.awaitIdle();

        assertEquals(0, frames.size());
    }

    @Test
    void 同一房间连续窗口的帧序严格递增() {
        List<JsonNode> frames = new CopyOnWriteArrayList<>();
        DanmakuBatcher batcher = new DanmakuBatcher(50, 300, 20, 256, "danmaku_batch", 1, 8);
        batcher.setFrameSink((roomId, json) -> {
            try {
                frames.add(MAPPER.readTree(json));
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });

        for (int window = 0; window < 3; window++) {
            batcher.offer("room-seq", message("u", "w" + window, false), false);
            batcher.flushAll();
        }
        batcher.awaitIdle();

        assertEquals(3, frames.size(), "每个窗口一帧");
        for (int i = 0; i < 3; i++) {
            assertEquals(i + 1, frames.get(i).get("seq").asLong(), "帧 seq 必须严格递增");
            assertEquals("w" + i, frames.get(i).get("items").get(0).get("message").asText());
        }
    }

    @Test
    void 多房间并发时不串序且不丢帧() {
        List<JsonNode> frames = new CopyOnWriteArrayList<>();
        DanmakuBatcher batcher = new DanmakuBatcher(50, 300, 20, 256);
        batcher.setFrameSink((roomId, json) -> {
            try {
                frames.add(MAPPER.readTree(json));
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });

        String[] rooms = {"room-a", "room-b", "room-c", "room-d", "room-e"};
        for (int window = 0; window < 2; window++) {
            for (String room : rooms) {
                batcher.offer(room, message("u", room + "-w" + window, false), false);
            }
            batcher.flushAll();
        }
        batcher.awaitIdle();

        assertEquals(rooms.length * 2, frames.size(), "每房间每窗口一帧");
        for (String room : rooms) {
            List<Long> seqs = new ArrayList<>();
            for (JsonNode frame : frames) {
                if (room.equals(frame.get("roomId").asText())) {
                    seqs.add(frame.get("seq").asLong());
                }
            }
            assertEquals(2, seqs.size(), room + " 应各收到两帧");
            assertEquals(1L, seqs.get(0).longValue(), room + " 首帧 seq 必须为 1");
            assertEquals(2L, seqs.get(1).longValue(), room + " 次帧 seq 必须为 2");
        }
    }

    @Test
    void 分片队列满时丢帧并计数() throws Exception {
        CountDownLatch sinkBlocked = new CountDownLatch(1);
        CountDownLatch releaseSink = new CountDownLatch(1);
        List<String> frames = new CopyOnWriteArrayList<>();

        // 单分片、队列容量 1：第 1 帧占用 worker，第 2 帧排队，第 3 帧必须被丢弃
        DanmakuBatcher batcher = new DanmakuBatcher(50, 300, 20, 256, "danmaku_batch", 1, 1);
        batcher.setFrameSink((roomId, json) -> {
            if (roomId.equals("room-block")) {
                sinkBlocked.countDown();
                try {
                    releaseSink.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            frames.add(json);
        });

        batcher.offer("room-block", message("u", "block", false), false);
        batcher.flushAll();
        assertTrue(sinkBlocked.await(5, TimeUnit.SECONDS), "第一帧应已进入扇出");

        batcher.offer("room-queued", message("u", "queued", false), false);
        batcher.flushAll();
        batcher.offer("room-dropped", message("u", "dropped", false), false);
        batcher.flushAll();

        releaseSink.countDown();
        batcher.awaitIdle();

        assertEquals(2, frames.size(), "只有排得下的两帧被扇出");
        assertEquals(1L, ((Number) batcher.stats().get("droppedFrames")).longValue(),
                "队列满的一帧应计入 droppedFrames");
    }

    @Test
    void 房间关闭后在途帧被丢弃() throws Exception {
        CountDownLatch sinkBlocked = new CountDownLatch(1);
        CountDownLatch releaseSink = new CountDownLatch(1);
        List<String> frames = new CopyOnWriteArrayList<>();

        DanmakuBatcher batcher = new DanmakuBatcher(50, 300, 20, 256, "danmaku_batch", 1, 8);
        batcher.setFrameSink((roomId, json) -> {
            if (roomId.equals("room-inflight")) {
                sinkBlocked.countDown();
                try {
                    releaseSink.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            frames.add(json);
        });

        batcher.offer("room-inflight", message("u", "inflight", false), false);
        batcher.flushAll();
        assertTrue(sinkBlocked.await(5, TimeUnit.SECONDS), "第一帧应已进入扇出");

        // 第二帧排队后房间被结束：worker 取出时发现已关闭，直接丢弃
        batcher.offer("room-closing", message("u", "closing", false), false);
        batcher.flushAll();
        batcher.removeRoom("room-closing");

        releaseSink.countDown();
        batcher.awaitIdle();

        assertEquals(1, frames.size(), "已关闭房间的在途帧不应再扇出");
        assertTrue(((Number) batcher.stats().get("droppedFrames")).longValue() >= 1,
                "关闭房间丢弃的帧应计入 droppedFrames");
    }
}
