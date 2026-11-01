package com.im.pivot.service;

import com.im.pivot.config.ModelConfig;
import com.im.pivot.dto.ChatStreamDTO;
import com.im.pivot.util.SseChunks;
import com.volcengine.ark.runtime.model.completion.chat.ChatMessage;
import com.volcengine.ark.runtime.model.completion.chat.ChatMessageRole;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * 通用 AI 对话服务（/api/ai/chat/stream）。
 *
 * <p>只负责「拼消息 + 把增量包装成 SSE 事件」，真正的方舟调用与取消逻辑
 * 在 {@link ArkStreamClient}，与对话小助手共用。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AIChatService {

    /** 历史消息上限，防止超出上下文窗口 */
    private static final int MAX_HISTORY = 50;

    private final ArkStreamClient arkStreamClient;
    private final SseChunks sse;

    /**
     * 通用对话流式响应。
     *
     * @param model         模型标识
     * @param userInput     用户输入
     * @param history       对话历史
     * @param cancelled     客户端是否已断开
     * @param chunkConsumer 消费每个 SSE 片段
     */
    public void getChatResponseStream(String model,
                                      String userInput,
                                      List<ChatStreamDTO.HistoryMessage> history,
                                      BooleanSupplier cancelled,
                                      Consumer<String> chunkConsumer) {
        ModelConfig config = arkStreamClient.resolve(model);
        if (config == null) {
            chunkConsumer.accept(sse.error("无效的模型选择"));
            return;
        }

        /**
         * 不注入任何 system 提示词：通用对话页就是「裸模型对话」。
         * 需要角色设定的场景走 ai_role 表（对话小助手），不要在这里偷偷加一句人设。
         */
        List<ChatMessage> chatMessages = new ArrayList<>();

        if (history != null && !history.isEmpty()) {
            int maxHistory = Math.min(history.size(), MAX_HISTORY);
            for (int i = history.size() - maxHistory; i < history.size(); i++) {
                ChatStreamDTO.HistoryMessage h = history.get(i);
                ChatMessageRole role = h.isAssistant() ? ChatMessageRole.ASSISTANT : ChatMessageRole.USER;
                chatMessages.add(ChatMessage.builder()
                        .role(role)
                        .content(h.content())
                        .build());
            }
        }

        chatMessages.add(ChatMessage.builder()
                .role(ChatMessageRole.USER)
                .content(userInput)
                .build());

        arkStreamClient.stream(config, chatMessages, null, null, cancelled,
                delta -> chunkConsumer.accept(sse.delta(delta)),
                error -> chunkConsumer.accept(sse.error(error)),
                () -> chunkConsumer.accept(sse.end()));
    }
}
