package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.client.AuthClient;
import com.im.pivot.dto.ChatStreamDTO;
import com.im.pivot.service.AIChatService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.Map;

/**
 * AI对话控制器
 */
@Slf4j
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AIController {
    private final AIChatService aiChatService;
    private final AuthClient authClient;

    /**
     * 处理AI对话请求（流式输出 - SSE）
     * @param model    模型标识
     * @param request  请求体（含消息和对话历史）
     * @param response HttpServletResponse
     */
    @PostMapping("/chat/stream")
    public void chatStream(@RequestParam String model,
                           @RequestBody ChatStreamDTO request,
                           HttpServletRequest httpRequest,
                           HttpServletResponse response) throws IOException {
        // 业务层自验 JWT：token 缺失/无效/im-auth 调用异常一律 401，不进入 SSE 输出
        String username = authenticate(httpRequest);
        if (username == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }

        response.setContentType("text/event-stream");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("Connection", "keep-alive");
        response.setHeader("X-Accel-Buffering", "no");

        PrintWriter writer = response.getWriter();

        aiChatService.getChatResponseStream(model, request.message(), request.history(), chunk -> {
            writer.write(chunk);
            writer.flush();
        });

        writer.flush();
    }

    /**
     * 业务层自验 JWT（fail-closed）
     * 读 Authorization: Bearer 头，Feign 调 im-auth /api/auth/validate 验证；
     * 若网关透传了 X-Username，要求与自验结果一致，不一致拒绝。
     * @return 验证通过返回用户名，否则返回 null
     */
    private String authenticate(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            log.warn("[AI接口拒绝] 缺少 Authorization 头");
            return null;
        }
        String username;
        try {
            R<Map<String, Object>> validateResult = authClient.validate(authHeader);
            Map<String, Object> result = validateResult != null ? validateResult.getData() : null;
            username = result != null ? (String) result.get("username") : null;
        } catch (Exception e) {
            log.warn("[AI接口拒绝] token 验证异常: {}", e.getMessage());
            return null;
        }
        if (username == null || username.isEmpty()) {
            log.warn("[AI接口拒绝] token 无效");
            return null;
        }
        // 双保险：若网关透传了 X-Username，必须与自验结果一致，否则拒绝
        String forwarded = request.getHeader("X-Username");
        if (forwarded != null && !forwarded.isEmpty() && !forwarded.equals(username)) {
            log.warn("[AI接口拒绝] X-Username({}) 与自验结果({}) 不一致", forwarded, username);
            return null;
        }
        return username;
    }
}
