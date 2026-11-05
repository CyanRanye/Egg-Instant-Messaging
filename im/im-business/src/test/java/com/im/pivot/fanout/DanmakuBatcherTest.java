package com.im.pivot.fanout;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.model.LiveStreamMessage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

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
        frames.clear();

        // 第二窗口同样 2000 条：不区分刷屏还是正常互动，只看是否超过阈值
        for (int i = 0; i < 2000; i++) {
            batcher.offer("room-flood", message("u" + i, "flood" + i, false), false);
        }
        batcher.flushAll();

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
        frames.clear();

        // 保留概率已收敛到 2%，此时主播发言必须仍然进帧
        for (int i = 0; i < 2000; i++) {
            batcher.offer("room-host", message("u" + i, "flood" + i, false), false);
        }
        long seq = batcher.offer("room-host", message("host", "important", true), true);
        assertTrue(seq > 0, "主播消息不应被采样丢弃");
        batcher.flushAll();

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

        assertEquals(0, frames.size(), "房间关闭后不应再收到该房间的帧");
    }

    @Test
    void 空房间不产生空帧() {
        List<String> frames = new CopyOnWriteArrayList<>();
        DanmakuBatcher batcher = new DanmakuBatcher(50, 300, 20, 256);
        batcher.setFrameSink((roomId, json) -> frames.add(json));

        batcher.flushAll();

        assertEquals(0, frames.size());
    }
}
