package com.im.pivot.service;

import com.im.pivot.config.ModelConfig;
import com.im.pivot.dto.ChatStreamDTO;
import com.volcengine.ark.runtime.model.completion.chat.ChatCompletionChunk;
import com.volcengine.ark.runtime.model.completion.chat.ChatCompletionRequest;
import com.volcengine.ark.runtime.model.completion.chat.ChatMessage;
import com.volcengine.ark.runtime.model.completion.chat.ChatMessageRole;
import com.volcengine.ark.runtime.service.ArkService;
import io.reactivex.Flowable;
import jakarta.annotation.PostConstruct;
import lombok.Getter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 智能对话服务
 */
@Getter
@Service
public class AIChatService {
    // API Key
    @Value("${ai.api-key}")
    private String apiKey;
    // ArkService 实例
    private ArkService arkService;
    // 模型配置
    private final Map<String, ModelConfig> modelConfigMap = new LinkedHashMap<>();

    /**
     * 初始化模型配置和 ArkService
     */
    @PostConstruct
    public void init() {
        arkService = ArkService.builder().apiKey(apiKey).build();
        modelConfigMap.put("deepseek-4.1-flash", new ModelConfig(
                "ep-20261027014628-8d2m9",
                "我是DeepSeek V4.1-flash"
        ));
        modelConfigMap.put("Kimi-3.1-Pro", new ModelConfig(
                "ep-20261027014838-n552j",
                "我是Kimi K3.1-Pro"
        ));
        modelConfigMap.put("GLM 5.3-flash", new ModelConfig(
                "ep-20261027014936-nhsrc",
                "我是GLM5.3-flash"
        ));
    }

    /**
     * 根据模型名称获取流式对话响应（SSE推送）
     * @param model         模型标识
     * @param userInput     用户输入
     * @param history       对话历史
     * @param chunkConsumer 消费每个SSE块
     */
    public void getChatResponseStream(String model, String userInput, List<ChatStreamDTO.HistoryMessage> history, Consumer<String> chunkConsumer) {
        ModelConfig config = modelConfigMap.get(model);
        if (config == null) {
            chunkConsumer.accept("data: 无效的模型选择\n\n");
            return;
        }

        // 初始化消息列表
        List<ChatMessage> chatMessages = new ArrayList<>();

        // 系统消息
        ChatMessage systemMessage = ChatMessage.builder()
                .role(ChatMessageRole.SYSTEM)
                .content(config.systemPrompt())
                .build();
        chatMessages.add(systemMessage);

        // 对话历史（仅保留最近 50 条，防止超出上下文窗口）
        if (history != null) {
            int maxHistory = Math.min(history.size(), 50);
            int start = history.size() - maxHistory;
            for (int i = start; i < history.size(); i++) {
                ChatStreamDTO.HistoryMessage h = history.get(i);
                ChatMessageRole role = h.isAssistant() ? ChatMessageRole.ASSISTANT : ChatMessageRole.USER;
                chatMessages.add(ChatMessage.builder()
                        .role(role)
                        .content(h.content())
                        .build());
            }
        }

        // 当前用户消息
        ChatMessage userMessage = ChatMessage.builder()
                .role(ChatMessageRole.USER)
                .content(userInput)
                .build();
        chatMessages.add(userMessage);

        // 创建流式请求
        ChatCompletionRequest request = ChatCompletionRequest.builder()
                .model(config.endpointId())
                .messages(chatMessages)
                .stream(true)
                .build();

        try {
            Flowable<ChatCompletionChunk> flowable = arkService.streamChatCompletion(request);
            for (ChatCompletionChunk chunk : flowable.blockingIterable()) {
                if (chunk.getChoices() != null && !chunk.getChoices().isEmpty()) {
                    ChatMessage delta = chunk.getChoices().get(0).getMessage();
                    String content = delta != null ? delta.stringContent() : null;
                    if (content != null && !content.isEmpty()) {
                        // 按照 SSE 格式输出每个片段
                        chunkConsumer.accept("data: " + content.replace("\n", "\\n").replace("\r", "") + "\n\n");
                    }
                }
            }
        } catch (Exception e) {
            chunkConsumer.accept("data: [ERROR] 请求失败: " + e.getMessage().replace("\n", " ") + "\n\n");
        }
    }
}