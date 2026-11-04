package com.im.pivot.service;

import com.im.pivot.dto.ChatStreamDTO;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * 通用 AI 对话服务（/api/ai/chat/stream）。
 *
 * <p>只负责「拼消息 + 把增量包装成 SSE 事件」，真正的方舟调用与取消逻辑
 * 在 {@link ArkStreamClient}，与对话小助手共用。</p>
 */
public interface AIChatService {
    /**
     * 通用对话流式响应。
     *
     * @param model         模型标识
     * @param userInput     用户输入
     * @param history       对话历史
     * @param cancelled     客户端是否已断开
     * @param chunkConsumer 消费每个 SSE 片段
     */
    void getChatResponseStream(String model,
                                      String userInput,
                                      List<ChatStreamDTO.HistoryMessage> history,
                                      BooleanSupplier cancelled,
                                      Consumer<String> chunkConsumer);
}
