package com.im.pivot.util;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * SSE 事件构造器。
 *
 * <p>载荷统一走 JSON，而不是把模型输出直接拼进 {@code data:} 行。原因：
 * 手工用 {@code content.replace("\n", "\\n")} 转义换行、前端再反转义时，
 * 只要模型输出里出现字面量 {@code \n}（贴代码、讲正则时非常常见）就会错乱；
 * JSON 编码天然处理换行、引号与反斜杠。</p>
 *
 * <p>事件类型：{@code d} 增量文本、{@code e} 错误、{@code end} 正常结束。
 * 前端据此区分「生成完了」和「连接中途断了」——后者需要给用户重试按钮。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SseChunks {

    public static final String TYPE_DELTA = "d";
    public static final String TYPE_ERROR = "e";
    public static final String TYPE_END = "end";

    private final ObjectMapper objectMapper;

    /** 一段增量文本 */
    public String delta(String text) {
        return event(TYPE_DELTA, text);
    }

    /** 一条错误信息，前端直接展示 */
    public String error(String message) {
        return event(TYPE_ERROR, message == null ? "AI 服务暂时不可用" : message);
    }

    /** 正常结束标记；被客户端取消时不发 */
    public String end() {
        return "data: {\"t\":\"end\"}\n\n";
    }

    private String event(String type, String content) {
        Map<String, String> payload = new LinkedHashMap<>(2);
        payload.put("t", type);
        payload.put("c", content);
        try {
            return "data: " + objectMapper.writeValueAsString(payload) + "\n\n";
        } catch (JsonProcessingException e) {
            // 理论上不会发生（String 键值对），兜底成错误事件避免连接悬着
            log.error("[SSE] 序列化失败", e);
            return "data: {\"t\":\"e\",\"c\":\"AI 返回内容无法解析\"}\n\n";
        }
    }
}
