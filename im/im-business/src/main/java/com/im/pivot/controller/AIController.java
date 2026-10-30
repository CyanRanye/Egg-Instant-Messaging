package com.im.pivot.controller;

import com.im.pivot.dto.ChatStreamDTO;
import com.im.pivot.security.SseRequestAuthenticator;
import com.im.pivot.service.AIChatService;
import com.im.pivot.util.SseStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;

/**
 * AI 对话控制器。
 *
 * <p>模型清单不在这里——统一由 {@link AiModelController#list} 提供，
 * 对话页与角色配置页共用同一个下拉数据源。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AIController {

    private final AIChatService aiChatService;
    private final SseRequestAuthenticator authenticator;

    /**
     * 处理AI对话请求（流式输出 - SSE）
     *
     * @param model    模型标识
     * @param request  请求体（含消息和对话历史）
     * @param response HttpServletResponse
     */
    @PostMapping("/chat/stream")
    public void chatStream(@RequestParam String model,
                           @RequestBody ChatStreamDTO request,
                           HttpServletRequest httpRequest,
                           HttpServletResponse response) throws IOException {
        // 业务层自验 JWT：token 缺失/无效一律 401，不进入 SSE 输出
        String username = authenticator.authenticate(httpRequest);
        if (username == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }

        try (SseStream out = SseStream.open(response)) {
            aiChatService.getChatResponseStream(
                    model, request.message(), request.history(),
                    out::clientGone,   // 客户端断开即停止生成
                    out::write);
        }
    }
}
