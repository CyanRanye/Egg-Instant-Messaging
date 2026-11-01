package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.dto.AiAssistDTO;
import com.im.pivot.security.SseRequestAuthenticator;
import com.im.pivot.service.AiAssistService;
import com.im.pivot.util.SseStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * 对话小助手接口。
 */
@RestController
@RequestMapping("/api/ai/assist")
@RequiredArgsConstructor
public class AiAssistController {
    private final AiAssistService aiAssistService;
    private final SseRequestAuthenticator authenticator;

    /**
     * 流式生成回复建议。
     */
    @PostMapping("/stream")
    public void stream(@RequestBody AiAssistDTO body,
                       HttpServletRequest httpRequest,
                       HttpServletResponse response) throws IOException {
        String username = authenticator.authenticate(httpRequest);
        if (username == null) {
            /**
             * 必须在写响应体之前把 401 吐出来，否则前端看到的是 200 + 空流
             */
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }

        try (SseStream out = SseStream.open(response)) {
            aiAssistService.streamAssist(username, body, out::clientGone, out::write);
        }
    }

    /**
     * 当前可用的助手角色（只暴露标识与展示名，<b>不含提示词</b>）。
     * 前端据此决定调用哪个 roleCode，避免把业务键写死在代码里。
     */
    @GetMapping("/roles")
    public R<List<Map<String, Object>>> roles(@RequestParam(defaultValue = "1") int roleType,
                                              HttpServletRequest httpRequest) {
        if (authenticator.authenticate(httpRequest) == null) {
            return R.unauthorized("未认证");
        }
        return R.ok(aiAssistService.listRoles(roleType));
    }
}
